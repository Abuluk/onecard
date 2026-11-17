#!/bin/sh

set -u
umask 077

k6_binary=$1
duration=$2
rate=$3
base_url=$4
data_path=$5
summary_path=$6
stdout_path=$7
stderr_path=$8
exit_path=$9
script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)

trap 'rm -f "$script_dir/k6.env" "$script_dir/account-perf-credentials.json"' EXIT HUP INT TERM
set -a
. "$script_dir/k6.env"
set +a
export BASE_URL="$base_url"
export ACCOUNT_PERF_DATA_FILE="$data_path"
export ACCOUNT_PERF_CREDENTIALS_FILE="$script_dir/account-perf-credentials.json"
export DURATION="$duration"
export RATE_PER_MINUTE="$rate"

set +e
"$k6_binary" run --summary-export "$summary_path" \
  --summary-trend-stats 'avg,min,med,max,p(90),p(95),p(99)' \
  "$script_dir/account-ledger.js" \
  >"$stdout_path" 2>"$stderr_path"
status=$?
printf '%s\n' "$status" >"$exit_path"
exit "$status"
