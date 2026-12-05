#!/usr/bin/env bash
# Stage the update on the existing Seoul service, then switch traffic after both checks pass.
set -euo pipefail
stage_only=false
case "${1:-}" in
  "") ;;
  --stage-only) stage_only=true ;;
  *) echo "Usage: bash deploy/update_coach.sh [--stage-only]" >&2; exit 2 ;;
esac
project=wellnesscoach-agentic-ai
region=asia-northeast3
service=wellnesscoach-api
root=$(cd "$(dirname "$0")/.." && pwd)
sha=$(git -C "$root" rev-parse --short=10 HEAD)
tag="check-$sha"
args=(--project="$project" --region="$region")
node -e 'if (typeof WebSocket !== "function") {console.error("Node 22+ is required for the voice smoke test.");process.exit(1)}'
before=$(gcloud run services describe "$service" "${args[@]}" --format=json)
url=$(python3 -c 'import json,sys;print(json.load(sys.stdin)["status"]["url"])' <<<"$before")
python3 -c 'import json,sys;t=json.load(sys.stdin)["status"]["traffic"];assert len([r for r in t if r.get("percent",0)>0])==1,"Existing traffic is split; review the release before changing traffic."' <<<"$before"
if python3 -c 'import json,sys;s=json.load(sys.stdin)["status"];sys.exit(0 if any(t.get("tag")==sys.argv[1] and t.get("revisionName") and t.get("url") for t in s["traffic"]) else 1)' "$tag" <<<"$before"; then
  echo "Reusing the staged revision for $tag."
else
  gcloud run deploy "$service" "${args[@]}" --source="$root/backend-python" \
    --build-service-account="projects/$project/serviceAccounts/wellnesscoach-build@$project.iam.gserviceaccount.com" \
    --update-env-vars="WELLNESS_MEDIA_PROVIDER=vertex,WELLNESS_VERTEX_LIVE_LOCATION=${WELLNESS_VERTEX_LIVE_LOCATION:-asia-south1}" \
    --timeout=1000s --tag="$tag" --no-traffic --quiet
fi
snapshot=$(gcloud run services describe "$service" "${args[@]}" --format=json)
read -r candidate revision < <(python3 -c 'import json,sys;r=next(x for x in json.load(sys.stdin)["status"]["traffic"] if x.get("tag")==sys.argv[1]);print(r["url"],r["revisionName"])' "$tag" <<<"$snapshot")
printf 'Checking %s at %s\n' "$revision" "$candidate"
python3 "$root/deploy/verify_service.py" "$candidate"
python3 "$root/deploy/verify_media.py" "$candidate"
if [[ "$stage_only" == true ]]; then
  echo "PASS staged revision $revision. Production traffic was not changed."
  exit 0
fi
# Do not overwrite traffic if someone else released while the checks were running.
expected=$(python3 -c 'import json,sys;print(next(x["revisionName"] for x in json.load(sys.stdin)["status"]["traffic"] if x.get("percent")==100))' <<<"$before")
current=$(gcloud run services describe "$service" "${args[@]}" --format=json | python3 -c 'import json,sys;print(next((x["revisionName"] for x in json.load(sys.stdin)["status"]["traffic"] if x.get("percent")==100),""))')
[[ "$expected" == "$current" ]] || { echo "Production changed during verification; candidate was not promoted." >&2; exit 1; }
gcloud run services update-traffic "$service" "${args[@]}" --to-revisions="$revision=100" --quiet
python3 "$root/deploy/verify_service.py" "$url"
final=$(gcloud run services describe "$service" "${args[@]}" --format=json)
python3 -c 'import json,sys;s=json.load(sys.stdin)["status"];assert any(t.get("revisionName")==sys.argv[1] and t.get("percent")==100 for t in s["traffic"]);print("PASS production revision",sys.argv[1],s["url"])' "$revision" <<<"$final"
