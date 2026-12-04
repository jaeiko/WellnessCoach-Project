#!/usr/bin/env bash
# Deploy the mobile API from Cloud Shell using the caller's Google Cloud identity.
set -euo pipefail

project=wellnesscoach-agentic-ai
region=asia-northeast3
service=wellnesscoach-api
root=$(cd "$(dirname "$0")/.." && pwd)
secret=${GEMINI_SECRET:-wellnesscoach-gemini}
runtime="wellnesscoach-api@${project}.iam.gserviceaccount.com"
builder="wellnesscoach-build@${project}.iam.gserviceaccount.com"

if [[ ! $secret =~ ^[A-Za-z0-9_-]{1,255}$ ]]; then
  echo 'GEMINI_SECRET must be a Secret Manager name in this project.' >&2
  exit 1
fi

# Confirm the target before making changes. Billing is linked by the project owner.
gcloud projects describe "$project" --format='value(projectId)' >/dev/null
if billing=$(gcloud billing projects describe "$project" --format='value(billingEnabled)' 2>/dev/null); then
  if [[ ${billing,,} == false ]]; then
    echo "Enable billing for this project before deploying: https://console.cloud.google.com/billing/linkedaccount?project=$project" >&2
    exit 1
  fi
fi
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com \
  secretmanager.googleapis.com iam.googleapis.com firestore.googleapis.com identitytoolkit.googleapis.com \
  generativelanguage.googleapis.com --project="$project" --quiet

# Use an existing enabled secret version, or accept the first key only in an interactive terminal.
secret_exists=$(gcloud secrets list --project="$project" --filter="name:$secret" --format='value(name.basename())')
version=''
if grep -Fxq "$secret" <<<"$secret_exists"; then
  version=$(gcloud secrets versions list "$secret" --project="$project" --filter='state=ENABLED' \
    --sort-by='~createTime' --limit=1 --format='value(name.basename())')
fi
if [[ -z $version ]]; then
  if [[ ! -t 0 ]]; then
    echo "Add an enabled Gemini server key version to Secret Manager ($secret), then rerun." >&2
    exit 1
  fi
  read -r -s -p 'Gemini 서버 API 키를 Cloud Shell에 입력하세요 (숨김): ' gemini_key
  printf '\n' >&2
  if [[ -z $gemini_key ]]; then echo 'A Gemini server key is required.' >&2; exit 1; fi
  if ! grep -Fxq "$secret" <<<"$secret_exists"; then
    gcloud secrets create "$secret" --project="$project" --replication-policy=user-managed --locations="$region"
  fi
  printf '%s' "$gemini_key" | gcloud secrets versions add "$secret" --project="$project" --data-file=-
  unset gemini_key
  version=$(gcloud secrets versions list "$secret" --project="$project" --filter='state=ENABLED' \
    --sort-by='~createTime' --limit=1 --format='value(name.basename())')
fi
[[ $version =~ ^[0-9]+$ ]] || { echo 'Unable to resolve an enabled secret version.' >&2; exit 1; }

for id in wellnesscoach-api wellnesscoach-build; do
  if ! gcloud iam service-accounts describe "$id@$project.iam.gserviceaccount.com" --project="$project" >/dev/null 2>&1; then
    gcloud iam service-accounts create "$id" --project="$project" --display-name="$id"
  fi
done
auth_role=wellnessCoachAuthUsers
if ! gcloud iam roles describe "$auth_role" --project="$project" >/dev/null 2>&1; then
  gcloud iam roles create "$auth_role" --project="$project" --title='WellnessCoach Firebase user lookup and erasure' \
    --permissions=firebaseauth.users.get,firebaseauth.users.delete --stage=GA
fi
for role in roles/datastore.user "projects/$project/roles/$auth_role"; do
  gcloud projects add-iam-policy-binding "$project" --member="serviceAccount:$runtime" --role="$role" --condition=None --quiet --format=none
done
gcloud secrets add-iam-policy-binding "$secret" --project="$project" --member="serviceAccount:$runtime" \
  --role=roles/secretmanager.secretAccessor --condition=None --quiet --format=none
gcloud projects add-iam-policy-binding "$project" --member="serviceAccount:$builder" --role=roles/run.builder --condition=None --quiet --format=none

# Mobile clients authenticate inside FastAPI with Firebase ID tokens. Cloud Run hosts the public HTTPS endpoint.
gcloud run deploy "$service" --project="$project" --region="$region" --source="$root/backend-python" \
  --service-account="$runtime" --build-service-account="projects/$project/serviceAccounts/$builder" \
  --min=0 --max=2 --cpu=1 --memory=1Gi --concurrency=8 --timeout=120s --cpu-throttling \
  --update-env-vars="WELLNESS_MODE=live,WELLNESS_FIREBASE_PROJECT=$project" \
  --update-secrets="GOOGLE_API_KEY=$secret:$version" --allow-unauthenticated \
  --startup-probe='httpGet.path=/health,httpGet.port=8080,periodSeconds=10,timeoutSeconds=5,failureThreshold=20' --quiet

url=$(gcloud run services describe "$service" --project="$project" --region="$region" --format='value(status.url)')
printf 'Cloud Run URL: %s\n' "$url"
python3 "$root/deploy/verify_service.py" "$url"
