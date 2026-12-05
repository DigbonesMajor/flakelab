// Test and repo names come from CI uploads, so everything here is set with textContent, never as HTML.

const VERDICTS = {
  TIMING: "Timing",
  ORDER_DEPENDENT: "Order-dependent",
  CONCURRENCY: "Concurrency",
  NOT_REPRODUCED: "Not reproduced",
  INCONCLUSIVE: "Inconclusive",
  PENDING: "Waiting for the lab",
};

let lastTrend = [];

const repoSelect = document.getElementById("repo");
const daysSelect = document.getElementById("days");

async function getJson(path, params) {
  const response = await fetch(path + "?" + new URLSearchParams(params));
  if (!response.ok) {
    throw new Error(path + " answered " + response.status);
  }
  return response.json();
}

function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined && text !== null) node.textContent = text;
  if (className) node.className = className;
  return node;
}

function svgEl(tag, attributes) {
  const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, value);
  return node;
}

const percent = (part, whole) => (whole === 0 ? 0 : Math.round((100 * part) / whole));
const shortSha = (sha) => sha.slice(0, 7);
const formatDay = (day) =>
  new Date(day + "T00:00:00Z").toLocaleDateString(undefined, { month: "short", day: "numeric", timeZone: "UTC" });
const formatTime = (instant) => new Date(instant).toLocaleString();

async function loadRepos() {
  const repos = await getJson("/api/dashboard/repos", {});
  document.getElementById("empty").hidden = repos.length > 0;
  const remembered = new URLSearchParams(location.search).get("repo");
  for (const repo of repos) repoSelect.append(el("option", repo));
  if (repos.includes(remembered)) repoSelect.value = remembered;
}

async function refresh() {
  const repo = repoSelect.value;
  if (!repo) return;
  history.replaceState(null, "", "?repo=" + encodeURIComponent(repo));
  const params = { repo, days: daysSelect.value };
  const [summary, trend, flakiest] = await Promise.all([
    getJson("/api/dashboard/summary", params),
    getJson("/api/dashboard/trend", params),
    getJson("/api/dashboard/flakiest", params),
  ]);
  showSummary(summary);
  lastTrend = trend;
  showTrend(trend);
  showFlakiest(repo, flakiest);
  document.getElementById("history-panel").hidden = true;
}

function showSummary(summary) {
  document.getElementById("commits").textContent = summary.commits;
  const flaky = document.getElementById("flaky-commits");
  flaky.textContent = summary.flakyCommits + " ";
  flaky.append(el("small", percent(summary.flakyCommits, summary.commits) + "%"));
  document.getElementById("flaky-tests").textContent = summary.flakyTests;

  const causes = document.getElementById("causes");
  causes.replaceChildren();
  const most = Math.max(1, ...summary.causes.map((c) => c.tests));
  for (const cause of summary.causes) {
    const item = el("li");
    const name = el("div", null, "name");
    name.append(el("span", VERDICTS[cause.cause] ?? cause.cause), el("strong", cause.tests));
    const track = el("div", null, "track");
    const fill = el("div", null, "fill");
    fill.style.width = (100 * cause.tests) / most + "%";
    track.append(fill);
    item.append(name, track);
    causes.append(item);
  }
  if (summary.causes.length === 0) causes.append(el("li", "No flaky tests in this window."));
}

function showTrend(days) {
  const svg = document.getElementById("trend");
  const tooltip = document.getElementById("tooltip");
  const width = svg.clientWidth || 600;
  const height = 220;
  const margin = { top: 8, right: 8, bottom: 22, left: 36 };
  const plotWidth = width - margin.left - margin.right;
  const plotHeight = height - margin.top - margin.bottom;
  svg.setAttribute("viewBox", `0 0 ${width} ${height}`);
  svg.replaceChildren();

  const shares = days.map((d) => percent(d.flakyCommits, d.commits));
  const top = Math.max(10, Math.ceil(Math.max(...shares) / 10) * 10);
  const y = (share) => margin.top + plotHeight - (share / top) * plotHeight;

  for (const tick of [0, top / 2, top]) {
    svg.append(svgEl("line", { class: "grid", x1: margin.left, x2: width - margin.right, y1: y(tick), y2: y(tick) }));
    const label = svgEl("text", { x: margin.left - 6, y: y(tick) + 4, "text-anchor": "end" });
    label.textContent = tick + "%";
    svg.append(label);
  }

  const slot = plotWidth / days.length;
  const barWidth = Math.max(2, Math.min(24, slot - 2));
  const labelEvery = Math.ceil(days.length / Math.max(2, Math.floor(plotWidth / 70)));
  days.forEach((day, i) => {
    const x = margin.left + i * slot + (slot - barWidth) / 2;
    const share = shares[i];
    const bar = svgEl("rect", {
      class: "bar", x, width: barWidth, y: y(share),
      height: Math.max(0, y(0) - y(share)), rx: Math.min(4, barWidth / 2),
    });
    const hit = svgEl("rect", { class: "hit", x: margin.left + i * slot, width: slot, y: margin.top, height: plotHeight });
    hit.addEventListener("mouseenter", () => {
      bar.classList.add("active");
      tooltip.textContent = day.commits === 0
        ? formatDay(day.day) + ": no builds"
        : `${formatDay(day.day)}: ${day.flakyCommits} of ${day.commits} commits (${share}%)`;
      tooltip.hidden = false;
      const box = svg.getBoundingClientRect();
      const scale = box.width / width;
      tooltip.style.left = Math.min(box.width - 160, (x + barWidth / 2) * scale) + "px";
      tooltip.style.top = "40px";
    });
    hit.addEventListener("mouseleave", () => {
      bar.classList.remove("active");
      tooltip.hidden = true;
    });
    svg.append(bar, hit);

    if (i % labelEvery === 0) {
      const label = svgEl("text", { x: x + barWidth / 2, y: height - 6, "text-anchor": "middle" });
      label.textContent = formatDay(day.day);
      svg.append(label);
    }
  });
}

function showFlakiest(repo, tests) {
  const body = document.getElementById("flakiest");
  body.replaceChildren();
  for (const test of tests) {
    const row = el("tr");
    const name = el("td");
    name.append(el("span", test.className, "test-class"), el("code", test.testName));
    const verdict = el("td");
    verdict.append(el("span", VERDICTS[test.latestVerdict ?? "PENDING"], "verdict"));
    const polluter = el("td");
    if (test.polluter) polluter.append(el("code", test.polluter));
    row.append(
      name,
      el("td", test.recentFlakyCommits, "num"),
      el("td", test.flakyCommits, "num"),
      el("td", formatTime(test.lastFlakyAt)),
      verdict,
      polluter,
    );
    row.addEventListener("click", () => {
      body.querySelectorAll("tr.selected").forEach((r) => r.classList.remove("selected"));
      row.classList.add("selected");
      showHistory(repo, test).catch(console.error);
    });
    body.append(row);
  }
  if (tests.length === 0) {
    const row = el("tr");
    const cell = el("td", "No test was flaky in this window.");
    cell.colSpan = 6;
    row.append(cell);
    body.append(row);
  }
}

async function showHistory(repo, test) {
  const commits = await getJson("/api/dashboard/history", {
    repo, className: test.className, testName: test.testName,
  });
  document.getElementById("history-test").textContent = test.testName;
  const body = document.getElementById("history");
  body.replaceChildren();
  for (const commit of commits) {
    const row = el("tr");
    const sha = el("td");
    sha.append(el("code", shortSha(commit.commitSha)));
    const verdict = el("td");
    verdict.append(el("span", VERDICTS[commit.verdict ?? "PENDING"], "verdict"));
    const polluter = el("td");
    if (commit.polluter) polluter.append(el("code", commit.polluter));
    row.append(sha, el("td", formatTime(commit.foundAt)), verdict, polluter);
    body.append(row);
  }
  const panel = document.getElementById("history-panel");
  panel.hidden = false;
  panel.scrollIntoView({ behavior: "smooth", block: "nearest" });
}

repoSelect.addEventListener("change", () => refresh().catch(console.error));
daysSelect.addEventListener("change", () => refresh().catch(console.error));
window.addEventListener("resize", () => showTrend(lastTrend));
loadRepos().then(refresh).catch(console.error);
