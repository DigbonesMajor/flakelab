#!/usr/bin/env bash
# Checks a fresh local deployment: two CI runs of one commit make a test flaky, the analyzer
# records the suspect, and KEDA starts a lab pod for it. Expects `kubectl port-forward
# svc/flakelab-api 8080:80` to be running.
set -euo pipefail

api=${API:-http://localhost:8080}
report=$(mktemp -d)
trap 'rm -rf "$report"' EXIT

cat > "$report/pass.xml" <<'XML'
<testsuite><testcase classname="dev.example.CheckoutTest" name="chargesCardOnce" time="0.1"/></testsuite>
XML
cat > "$report/fail.xml" <<'XML'
<testsuite><testcase classname="dev.example.CheckoutTest" name="chargesCardOnce" time="0.1"><failure message="expected 1 but was 2"/></testcase></testsuite>
XML

# KEDA takes the lab down to zero pods while there is nothing to investigate
for _ in $(seq 40); do
  [[ $(kubectl get deployment flakelab-lab -o jsonpath='{.spec.replicas}') == 0 ]] && break
  sleep 3
done
[[ $(kubectl get deployment flakelab-lab -o jsonpath='{.spec.replicas}') == 0 ]] \
  || { echo "the idle lab didn't scale to zero"; exit 1; }
echo "the idle lab is at zero pods"

commit=$(printf 'smoke-%s' "$(date +%s)" | sha1sum | cut -c1-40)
for outcome in pass fail; do
  curl -fsS -F repo=acme/smoke -F commit="$commit" -F runId="$commit-$outcome" \
    -F reports=@"$report/$outcome.xml" "$api/api/runs" > /dev/null
done
echo "uploaded a passing and a failing run of $commit"

lookup="$api/api/known-flakes?repo=acme/smoke&className=dev.example.CheckoutTest&testName=chargesCardOnce"
for _ in $(seq 60); do
  if curl -fsS "$lookup" | grep -q '"known":true'; then
    echo "the analyzer found the flaky test"
    break
  fi
  sleep 2
done
curl -fsS "$lookup" | grep -q '"known":true' || { echo "the test never became a known flake"; exit 1; }

for _ in $(seq 60); do
  replicas=$(kubectl get deployment flakelab-lab -o jsonpath='{.status.readyReplicas}')
  if [[ ${replicas:-0} -ge 1 ]]; then
    echo "KEDA scaled the lab to $replicas pod(s) for the suspect"
    exit 0
  fi
  sleep 5
done
echo "the lab never scaled up"
kubectl get scaledobject,hpa,deployment -o wide
exit 1
