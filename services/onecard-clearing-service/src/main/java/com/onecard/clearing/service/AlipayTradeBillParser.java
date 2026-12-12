package com.onecard.clearing.service;

import com.onecard.clearing.entity.AlipayTradeBillRow;
import com.onecard.common.exception.BizException;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Component;

@Component
public class AlipayTradeBillParser {
    private static final Charset BILL_CHARSET = Charset.forName("GB18030");
    private static final DateTimeFormatter BILL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_ARCHIVE_CONTENT_BYTES = 10 * 1024 * 1024;
    private static final String PROVIDER_TRADE_NO = "支付宝交易号";
    private static final String MERCHANT_ORDER_NO = "商户订单号";
    private static final String BUSINESS_TYPE = "业务类型";
    private static final String ORDER_AMOUNT = "订单金额（元）";
    private static final String SERVICE_FEE = "服务费（元）";
    private static final String REFUND_REQUEST_NO = "退款批次号/请求号";
    private static final String COMPLETED_AT = "完成时间";

    public List<AlipayTradeBillRow> parse(byte[] fileBytes) {
        if (fileBytes == null || fileBytes.length == 0) {
            throw new BizException("RECONCILIATION_FILE_EMPTY", "Alipay trade bill file is empty");
        }
        byte[] detailCsv = extractDetailCsv(fileBytes);
        String csv = new String(detailCsv, BILL_CHARSET);
        int headerOffset = findHeaderOffset(csv);
        if (headerOffset < 0) {
            throw new BizException("RECONCILIATION_HEADER_INVALID", "Alipay trade bill detail header was not found");
        }
        return parseRows(csv.substring(headerOffset));
    }

    private static byte[] extractDetailCsv(byte[] fileBytes) {
        if (fileBytes.length < 2 || fileBytes[0] != 'P' || fileBytes[1] != 'K') return fileBytes;
        try (ZipInputStream archive = new ZipInputStream(new ByteArrayInputStream(fileBytes), BILL_CHARSET)) {
            ZipEntry entry;
            byte[] detail = null;
            int contentBytes = 0;
            while ((entry = archive.getNextEntry()) != null) {
                String name = entry.getName();
                if (!entry.isDirectory()) {
                    byte[] entryBytes = archive.readNBytes(MAX_ARCHIVE_CONTENT_BYTES + 1);
                    if (entryBytes.length > MAX_ARCHIVE_CONTENT_BYTES
                            || contentBytes + entryBytes.length > MAX_ARCHIVE_CONTENT_BYTES) {
                        throw new BizException("RECONCILIATION_FILE_INVALID", "Alipay bill archive expands beyond 10 MiB");
                    }
                    contentBytes += entryBytes.length;
                    if (name.endsWith(".csv") && !name.contains("汇总")) {
                        if (detail != null) {
                            throw new BizException("RECONCILIATION_FILE_AMBIGUOUS", "Alipay bill archive has multiple detail CSV files");
                        }
                        detail = entryBytes;
                    }
                }
                archive.closeEntry();
            }
            if (detail == null) {
                throw new BizException("RECONCILIATION_DETAIL_MISSING", "Alipay bill archive has no detail CSV file");
            }
            return detail;
        } catch (IOException invalidArchive) {
            throw new BizException("RECONCILIATION_ARCHIVE_INVALID", "Alipay bill archive could not be read");
        }
    }

    private static int findHeaderOffset(String csv) {
        try (BufferedReader reader = new BufferedReader(new StringReader(csv))) {
            int offset = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                String normalized = line.startsWith("\uFEFF") ? line.substring(1) : line;
                if (normalized.startsWith(PROVIDER_TRADE_NO + ",")
                        && normalized.contains(MERCHANT_ORDER_NO)
                        && normalized.contains(BUSINESS_TYPE)) {
                    return offset;
                }
                int actualStart = csv.indexOf(line, offset);
                offset = actualStart + line.length();
                if (offset < csv.length() && csv.charAt(offset) == '\r') offset++;
                if (offset < csv.length() && csv.charAt(offset) == '\n') offset++;
            }
            return -1;
        } catch (IOException impossible) {
            throw new IllegalStateException("In-memory Alipay bill reader failed", impossible);
        }
    }

    private static List<AlipayTradeBillRow> parseRows(String csv) {
        if (csv.startsWith("\uFEFF")) csv = csv.substring(1);
        List<List<String>> records = parseCsv(csv);
        if (records.isEmpty()) {
            throw new BizException("RECONCILIATION_HEADER_INVALID", "Alipay trade bill detail header was not found");
        }
        Map<String, Integer> headers = new LinkedHashMap<>();
        List<String> header = records.getFirst();
        for (int index = 0; index < header.size(); index++) headers.put(header.get(index).trim(), index);
        requireHeaders(headers);
        List<AlipayTradeBillRow> rows = new ArrayList<>();
        for (int index = 1; index < records.size(); index++) {
            List<String> record = records.get(index);
            if (record.size() == 1 && record.getFirst().isBlank()) continue;
            String merchantOrderNo = value(record, headers, MERCHANT_ORDER_NO);
            String businessType = value(record, headers, BUSINESS_TYPE);
            if (merchantOrderNo.isBlank() && businessType.isBlank()) continue;
            rows.add(new AlipayTradeBillRow(index + 1,
                    value(record, headers, PROVIDER_TRADE_NO), merchantOrderNo, businessType,
                    money(value(record, headers, ORDER_AMOUNT)), money(value(record, headers, SERVICE_FEE)),
                    value(record, headers, REFUND_REQUEST_NO), time(value(record, headers, COMPLETED_AT))));
        }
        return List.copyOf(rows);
    }

    private static List<List<String>> parseCsv(String csv) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < csv.length(); index++) {
            char current = csv.charAt(index);
            if (quoted) {
                if (current == '"' && index + 1 < csv.length() && csv.charAt(index + 1) == '"') {
                    field.append('"');
                    index++;
                } else if (current == '"') {
                    quoted = false;
                } else {
                    field.append(current);
                }
            } else if (current == '"' && field.isEmpty()) {
                quoted = true;
            } else if (current == ',') {
                record.add(field.toString());
                field.setLength(0);
            } else if (current == '\r' || current == '\n') {
                record.add(field.toString());
                field.setLength(0);
                if (!record.stream().allMatch(String::isEmpty)) records.add(List.copyOf(record));
                record.clear();
                if (current == '\r' && index + 1 < csv.length() && csv.charAt(index + 1) == '\n') index++;
            } else {
                field.append(current);
            }
        }
        if (quoted) throw new BizException("RECONCILIATION_CSV_INVALID", "Alipay trade bill CSV has an unclosed quoted field");
        if (!record.isEmpty() || !field.isEmpty()) {
            record.add(field.toString());
            if (!record.stream().allMatch(String::isEmpty)) records.add(List.copyOf(record));
        }
        return records;
    }

    private static void requireHeaders(Map<String, Integer> headers) {
        if (!headers.containsKey(PROVIDER_TRADE_NO) || !headers.containsKey(MERCHANT_ORDER_NO)
                || !headers.containsKey(BUSINESS_TYPE) || !headers.containsKey(ORDER_AMOUNT)) {
            throw new BizException("RECONCILIATION_HEADER_INVALID", "Alipay trade bill detail is missing required columns");
        }
    }

    private static String value(List<String> record, Map<String, Integer> headers, String name) {
        Integer index = headers.get(name);
        return index == null || index >= record.size() ? "" : record.get(index).trim();
    }

    private static BigDecimal money(String value) {
        if (value.isEmpty()) return null;
        try {
            return new BigDecimal(value.replace(",", ""));
        } catch (NumberFormatException invalidAmount) {
            throw new BizException("RECONCILIATION_AMOUNT_INVALID", "Alipay bill amount is invalid");
        }
    }

    private static LocalDateTime time(String value) {
        if (value.isEmpty()) return null;
        try {
            return LocalDateTime.parse(value, BILL_TIME);
        } catch (DateTimeParseException invalidTime) {
            throw new BizException("RECONCILIATION_TIME_INVALID", "Alipay bill completion time is invalid");
        }
    }
}
