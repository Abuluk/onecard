import argparse
from pathlib import Path
import re
import sys


RESOURCE_CALLS = (
    ("JDBC connection", re.compile(r"\bDriverManager\s*\.\s*getConnection\s*\(")),
    ("JDBC connection", re.compile(r"\b(?!DriverManager\b)[A-Za-z_$][\w$]*\s*\.\s*getConnection\s*\(")),
    ("JDBC statement", re.compile(r"\b[A-Za-z_$][\w$]*\s*\.\s*(?:createStatement|prepareStatement|prepareCall)\s*\(")),
    ("JDBC result set", re.compile(r"\b[A-Za-z_$][\w$]*\s*\.\s*executeQuery\s*\(")),
)
HIKARI_CREATION = re.compile(r"\bnew\s+(?:com\s*\.\s*zaxxer\s*\.\s*hikari\s*\.\s*)?HikariDataSource\s*\(")
TRY_RESOURCE = re.compile(r"\btry\s*\(")
CLASS_DECLARATION = re.compile(r"\b(?:class|record|enum)\s+[A-Za-z_$][\w$]*[^{};]*\{")
HIKARI_FIELD = re.compile(
    r"(?m)^\s*(?:private|protected|public)\s+(?:(?:static|final)\s+)*"
    r"(?:com\s*\.\s*zaxxer\s*\.\s*hikari\s*\.\s*)?HikariDataSource\s+([A-Za-z_$][\w$]*)\b"
)
AFTER_EACH = re.compile(r"@(?:[A-Za-z_$][\w$]*\s*\.\s*)*AfterEach\b")


def mask_non_code(source):
    """Replace Java comments and literals with spaces while preserving offsets."""
    masked = list(source)
    index = 0
    state = "code"

    def blank(start, end):
        for position in range(start, end):
            if masked[position] not in "\r\n":
                masked[position] = " "

    while index < len(source):
        if state == "code":
            if source.startswith("//", index):
                blank(index, index + 2)
                index += 2
                state = "line_comment"
                continue
            if source.startswith("/*", index):
                blank(index, index + 2)
                index += 2
                state = "block_comment"
                continue
            if source.startswith('"""', index):
                blank(index, index + 3)
                index += 3
                state = "text_block"
                continue
            if source[index] == '"':
                blank(index, index + 1)
                index += 1
                state = "string"
                continue
            if source[index] == "'":
                blank(index, index + 1)
                index += 1
                state = "character"
                continue
            index += 1
            continue

        if state == "line_comment":
            if source[index] in "\r\n":
                state = "code"
            else:
                blank(index, index + 1)
            index += 1
            continue

        if state == "block_comment":
            if source.startswith("*/", index):
                blank(index, index + 2)
                index += 2
                state = "code"
            else:
                blank(index, index + 1)
                index += 1
            continue

        if state == "text_block":
            if source.startswith('"""', index):
                blank(index, index + 3)
                index += 3
                state = "code"
            elif source[index] == "\\":
                blank(index, min(index + 2, len(source)))
                index += 2
            else:
                blank(index, index + 1)
                index += 1
            continue

        if source[index] == "\\":
            blank(index, min(index + 2, len(source)))
            index += 2
        elif (state == "string" and source[index] == '"') or (
            state == "character" and source[index] == "'"
        ):
            blank(index, index + 1)
            index += 1
            state = "code"
        else:
            blank(index, index + 1)
            index += 1

    return "".join(masked)


def matching_delimiter(source, opening, left, right):
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == left:
            depth += 1
        elif source[index] == right:
            depth -= 1
            if depth == 0:
                return index
    return None


def try_resource_ranges(source):
    ranges = []
    for match in TRY_RESOURCE.finditer(source):
        opening = source.find("(", match.start(), match.end())
        closing = matching_delimiter(source, opening, "(", ")")
        if closing is not None:
            ranges.append((opening, closing + 1))
    return ranges


def enclosing_classes(source):
    classes = []
    for match in CLASS_DECLARATION.finditer(source):
        opening = source.rfind("{", match.start(), match.end())
        closing = matching_delimiter(source, opening, "{", "}")
        if closing is not None:
            classes.append((opening, closing))
    return classes


def has_after_each_close(source, class_start, class_end):
    class_source = source[class_start:class_end]
    fields = set(HIKARI_FIELD.findall(class_source))
    if not fields:
        return set()

    closed_fields = set()
    for annotation in AFTER_EACH.finditer(class_source):
        method_start = class_source.find("{", annotation.end())
        if method_start == -1:
            continue
        method_end = matching_delimiter(class_source, method_start, "{", "}")
        if method_end is None:
            continue
        method_source = class_source[method_start:method_end]
        for field in fields:
            close_call = re.compile(
                r"\b(?:this\s*\.\s*)?" + re.escape(field) + r"\s*\.\s*close\s*\("
            )
            if close_call.search(method_source):
                closed_fields.add(field)
    return closed_fields


def check_source(source, path):
    code = mask_non_code(source)
    managed_ranges = try_resource_ranges(code)
    findings = []

    for label, pattern in RESOURCE_CALLS:
        for match in pattern.finditer(code):
            if any(start <= match.start() < end for start, end in managed_ranges):
                continue
            line = code.count("\n", 0, match.start()) + 1
            findings.append(f"{path}:{line}: {label} acquisition must use try-with-resources")

    class_ranges = enclosing_classes(code)
    for match in HIKARI_CREATION.finditer(code):
        if any(start <= match.start() < end for start, end in managed_ranges):
            continue
        owner = min(
            (bounds for bounds in class_ranges if bounds[0] < match.start() < bounds[1]),
            key=lambda bounds: bounds[1] - bounds[0],
            default=None,
        )
        managed_fields = has_after_each_close(code, *owner) if owner else set()
        prefix = code[max(0, match.start() - 240):match.start()]
        assignment = re.search(r"\b([A-Za-z_$][\w$]*)\s*=\s*$", prefix)
        if assignment:
            variable = assignment.group(1)
            if variable in managed_fields:
                continue
            scope_end = owner[1] if owner else len(code)
            close_call = re.compile(r"\b" + re.escape(variable) + r"\s*\.\s*close\s*\(")
            if close_call.search(code[match.end():scope_end]):
                continue
        line = code.count("\n", 0, match.start()) + 1
        findings.append(f"{path}:{line}: HikariDataSource must use try-with-resources or close in @AfterEach")

    return findings


def java_sources(root):
    source_roots = (root / "common", root / "gateway", root / "apis", root / "services")
    for module_root in source_roots:
        if not module_root.exists():
            continue
        for path in module_root.rglob("*.java"):
            parts = path.parts
            if "target" in parts or "generated" in parts:
                continue
            if any(parts[index:index + 3] in (("src", "main", "java"), ("src", "test", "java"))
                   for index in range(max(0, len(parts) - 2))):
                yield path


def main(argv=None):
    parser = argparse.ArgumentParser(description="Check Java JDBC and Hikari resource lifecycles.")
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="repository root to scan (defaults to the repository containing this script)",
    )
    arguments = parser.parse_args(argv)
    root = arguments.root.resolve()
    sources = sorted(java_sources(root))
    if not sources:
        print(f"No Java main/test sources found under {root}", file=sys.stderr)
        return 2

    findings = []
    for path in sources:
        findings.extend(check_source(path.read_text(encoding="utf-8"), path.relative_to(root)))
    if findings:
        print("Java resource lifecycle check failed:")
        print("\n".join(f"- {finding}" for finding in findings))
        return 1

    print(f"Java resource lifecycle check passed for {len(sources)} source files.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
