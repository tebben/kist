#!/usr/bin/env bash
# OCR bench on the phone: scripts/ocr-bench.sh [label] [skip]
#   Pushes scripts/ocr-bench/set into Kist Dev's files, reads every image with PaddleOCR and with the Gemma picked
#   in Local Engine, scores both against the printed text and times the production enrichment call per image.
#   No vault database is opened for writing. The report lands in eval-results/ocr-<time>-<label>/.
#   skip: comma-separated phases to leave out: paddle, gemma, enrich.
source "$(dirname "$0")/lib.sh"

label="${1:-run}"
skip="${2:-}"
package="$DEBUG_PACKAGE"
require_device
adb shell pm path "$package" >/dev/null 2>&1 || die "Kist Dev is not installed: run 'just deploy' first."

adb shell svc power stayon usb
trap 'adb shell svc power stayon false >/dev/null 2>&1 || true' EXIT

# Copy the set into the app's private files (run-as can read /data/local/tmp).
tmp=/data/local/tmp/kist-ocr-bench
adb shell rm -rf "$tmp" && adb shell mkdir -p "$tmp"
adb push scripts/ocr-bench/set/. "$tmp/" >/dev/null
adb shell chmod -R a+r "$tmp"
adb shell run-as "$package" sh -c "'rm -rf files/ocr-bench/set files/ocr-bench/status; mkdir -p files/ocr-bench/set; cp $tmp/* files/ocr-bench/set/'"
adb shell rm -rf "$tmp"

# A fresh process: models left in RAM by earlier work would skew load times and memory, and slow decoding.
adb shell am force-stop "$package"
adb shell am start -n "$package/$RELEASE_PACKAGE.MainActivity" >/dev/null
sleep 2
extras=(--es label "$label")
[[ -n "$skip" ]] && extras+=(--es skip "$skip")
adb shell am broadcast -a "$package.RUN_OCR_BENCH" -n "$package/$package.DebugOcrBenchReceiver" "${extras[@]}" >/dev/null
echo "OCR bench '$label' started on the phone. Keep Kist Dev open and idle; this takes several minutes."

last=""
started=$(date +%s)
while true; do
    sleep 3
    status=$(adb shell run-as "$package" cat files/ocr-bench/status 2>/dev/null | tr -d '\r' || true)
    if [[ -z "$status" ]]; then
        (( $(date +%s) - started > 60 )) && die "The bench did not start. Check 'just logs' for KistOcrBench lines."
        continue
    fi
    [[ "$status" != "$last" ]] && echo "  $status"
    last="$status"
    case "$status" in
        done\ *) break ;;
        failed*) die "OCR bench failed: ${status#failed }" ;;
    esac
done

remote="${status#done }"
out="eval-results/ocr-$(basename "$remote")"
mkdir -p "$out"
adb shell run-as "$package" cat "$remote/report.md" > "$out/report.md"
adb shell run-as "$package" cat "$remote/results.tsv" > "$out/results.tsv"
echo
sed -n '/^## Summary/,/^## Per image/p' "$out/report.md" | sed '$d'
echo "Full report: $out/report.md"
