#!/usr/bin/env bash
# Ask eval on the phone: scripts/eval.sh [label] [only]
#   Runs the ~50 eval questions through Kist Dev's real models (EmbeddingGemma 2 + the Gemma picked in Local Engine)
#   against a fixed eval vault in its own database (kist_eval.db). Kist Dev's own memories are never touched.
#   The report lands in eval-results/<time>-<label>/ and, on the phone, in Downloads/Kist eval.
#   only: comma-separated question ids, categories (place, ticket, …) or a language (nl, en).
source "$(dirname "$0")/lib.sh"

label="${1:-run}"
only="${2:-}"
package="$DEBUG_PACKAGE"
require_device
adb shell pm path "$package" >/dev/null 2>&1 || die "Kist Dev is not installed: run 'just deploy' first."

# Keep the screen on while plugged in, so the run is not paused or killed in the background.
adb shell svc power stayon usb
trap 'adb shell svc power stayon false >/dev/null 2>&1 || true' EXIT

adb shell run-as "$package" rm -f files/eval/status
adb shell am start -n "$package/$RELEASE_PACKAGE.MainActivity" >/dev/null
sleep 2
extras=(--es label "$label")
[[ -n "$only" ]] && extras+=(--es only "$only")
adb shell am broadcast -a "$package.RUN_EVAL" -n "$package/$package.DebugEvalReceiver" "${extras[@]}" >/dev/null
echo "Ask eval '$label' started on the phone. Keep Kist Dev open; this takes a few minutes."

last=""
started=$(date +%s)
while true; do
    sleep 3
    status=$(adb shell run-as "$package" cat files/eval/status 2>/dev/null | tr -d '\r' || true)
    if [[ -z "$status" ]]; then
        (( $(date +%s) - started > 60 )) && die "The eval did not start. Check 'just logs' for KistEval lines."
        continue
    fi
    [[ "$status" != "$last" ]] && echo "  $status"
    last="$status"
    case "$status" in
        done\ *) break ;;
        failed*) die "Eval failed: ${status#failed }" ;;
    esac
done

remote="${status#done }"
out="eval-results/$(basename "$remote")"
mkdir -p "$out"
adb shell run-as "$package" cat "$remote/report.md" > "$out/report.md"
adb shell run-as "$package" cat "$remote/results.tsv" > "$out/results.tsv"
echo
sed -n '/^## Score/,/^## By category/p' "$out/report.md" | sed '$d'
echo "Full report: $out/report.md (also in Downloads/Kist eval on the phone)"
