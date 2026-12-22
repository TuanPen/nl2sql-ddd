/* ! Nl2SqlWidget · 问一问 JS SDK 无框架依赖 IIFE，零外部资源；挂 window.Nl2SqlWidget。 */
(function (global) {
  "use strict";

  var VERSION = "1.1.0";

  /* 样式（注入，作用域限死在 .nl2sql-w 内） */

  var STYLE = `
.nl2sql-w {
  --nl2sql-primary: #1f6feb; --nl2sql-surface: #fff; --nl2sql-text: #303133;
  --nl2sql-sub: #909399; --nl2sql-line: #e4e7ed; --nl2sql-soft: #f7f9fc;
  --nl2sql-grid: currentColor; --nl2sql-radius: 14px; --nl2sql-width: 400px;
  --nl2sql-font: -apple-system, "Segoe UI", "Microsoft YaHei", sans-serif;
  --nl2sql-z: 2147483000;
  font: 13.5px/1.6 var(--nl2sql-font); color: var(--nl2sql-text);
}
.nl2sql-w * { box-sizing: border-box; }
.nl2sql-w button { font: inherit; cursor: pointer; border-radius: 8px; padding: 7px 14px;
  border: 1px solid var(--nl2sql-primary); background: var(--nl2sql-primary); color: #fff; }
.nl2sql-w button:hover { filter: brightness(.94); }
.nl2sql-w button:disabled { opacity: .55; cursor: not-allowed; }
.nl2sql-w button.w-ghost { background: var(--nl2sql-surface); color: var(--nl2sql-primary); }
.nl2sql-w button.w-ghost:hover { background: var(--nl2sql-soft); }
.nl2sql-w textarea { font: inherit; color: var(--nl2sql-text); background: var(--nl2sql-surface);
  width: 100%; border: 1px solid var(--nl2sql-line); border-radius: 8px; padding: 8px 10px; outline: none; }
.nl2sql-w textarea:focus { border-color: var(--nl2sql-primary); }
.nl2sql-w .w-sub { color: var(--nl2sql-sub); font-size: 12px; }

.nl2sql-w .w-fab { position: fixed; right: 24px; bottom: 24px; z-index: var(--nl2sql-z);
  width: 56px; height: 56px; padding: 0; border: 0; border-radius: 50%;
  background: var(--nl2sql-primary); color: #fff;
  box-shadow: 0 8px 24px rgba(31,111,235,.36);
  display: flex; align-items: center; justify-content: center;
  transition: transform .18s ease, box-shadow .18s ease; }
.nl2sql-w .w-fab:hover { transform: translateY(-2px) scale(1.05); box-shadow: 0 12px 30px rgba(31,111,235,.45); }
.nl2sql-w .w-fab svg { width: 25px; height: 25px; }
.nl2sql-w .w-fab .w-ic-close { display: none; }
.nl2sql-w .w-fab.is-open .w-ic-chat { display: none; }
.nl2sql-w .w-fab.is-open .w-ic-close { display: block; }
.nl2sql-w .w-fab .w-dot { position: absolute; right: 3px; top: 3px; width: 11px; height: 11px;
  border-radius: 50%; background: #36c17a; border: 2px solid var(--nl2sql-surface); }
.nl2sql-w .w-fab.is-open .w-dot { display: none; }
.nl2sql-w .w-fab-label { position: fixed; right: 90px; bottom: 38px; z-index: var(--nl2sql-z);
  background: var(--nl2sql-surface); color: var(--nl2sql-text); border: 1px solid var(--nl2sql-line);
  border-radius: 8px; padding: 6px 12px; font-size: 12.5px;
  box-shadow: 0 4px 14px rgba(0,0,0,.08); white-space: nowrap;
  opacity: 0; transform: translateX(6px); pointer-events: none; transition: opacity .18s ease, transform .18s ease; }
.nl2sql-w .w-fab:hover + .w-fab-label { opacity: 1; transform: translateX(0); }
.nl2sql-w .w-fab.is-open + .w-fab-label { display: none; }
.nl2sql-w.pos-left .w-fab { right: auto; left: 24px; }
.nl2sql-w.pos-left .w-fab-label { right: auto; left: 90px; transform: translateX(-6px); }
.nl2sql-w.pos-left .w-fab:hover + .w-fab-label { transform: translateX(0); }

.nl2sql-w .w-panel { position: fixed; right: 24px; bottom: 92px; z-index: calc(var(--nl2sql-z) + 1);
  width: var(--nl2sql-width); height: min(620px, calc(100vh - 130px));
  background: var(--nl2sql-surface); border: 1px solid var(--nl2sql-line);
  border-radius: var(--nl2sql-radius);
  box-shadow: 0 16px 48px rgba(16,32,64,.20);
  display: flex; flex-direction: column; overflow: hidden;
  opacity: 0; visibility: hidden; transform: translateY(14px) scale(.97); transform-origin: bottom right;
  transition: opacity .2s ease, transform .2s ease, visibility .2s; }
.nl2sql-w .w-panel.is-open { opacity: 1; visibility: visible; transform: none; }
.nl2sql-w.pos-left .w-panel { right: auto; left: 24px; transform-origin: bottom left; }
.nl2sql-w .w-head { flex: 0 0 auto; padding: 12px 14px; background: var(--nl2sql-primary);
  color: #fff; display: flex; align-items: center; gap: 8px; }
.nl2sql-w .w-head-txt { flex: 1; min-width: 0; }
.nl2sql-w .w-head-txt b { display: block; font-size: 15px; font-weight: 600; }
.nl2sql-w .w-head-txt span { display: block; font-size: 11.5px; opacity: .85;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.nl2sql-w .w-icon { flex: 0 0 auto; width: 30px; height: 30px; padding: 0; border: 0;
  background: transparent; color: #fff; border-radius: 6px;
  display: flex; align-items: center; justify-content: center; }
.nl2sql-w .w-icon:hover { background: rgba(255,255,255,.18); filter: none; }
.nl2sql-w .w-icon svg { width: 16px; height: 16px; }
.nl2sql-w .w-body { flex: 1 1 auto; overflow-y: auto; padding: 14px; }
.nl2sql-w .w-foot { flex: 0 0 auto; padding: 10px 14px 12px;
  border-top: 1px solid var(--nl2sql-line); background: var(--nl2sql-soft); }
.nl2sql-w .w-foot textarea { resize: none; min-height: 54px; max-height: 110px; }
.nl2sql-w .w-foot-row { display: flex; align-items: center; gap: 8px; margin-top: 8px; }
.nl2sql-w .w-foot-row .w-hint { flex: 1; }

.nl2sql-w .w-banner { display: none; border-radius: 8px; padding: 9px 11px;
  margin-bottom: 12px; font-size: 12.5px; }
.nl2sql-w .w-banner.show { display: block; }
.nl2sql-w .w-banner.err { background: #fdecec; color: #a12b2b; border: 1px solid #f5c6c6; }
.nl2sql-w .w-banner.info { background: #eef3ff; color: #1a4f9c; border: 1px solid #cfdffb; }
.nl2sql-w .w-chips { display: flex; flex-wrap: wrap; gap: 7px; margin-bottom: 12px; }
.nl2sql-w .w-chip { border: 1px solid var(--nl2sql-line); background: var(--nl2sql-soft);
  color: var(--nl2sql-text); border-radius: 999px; padding: 5px 11px; font-size: 12px; cursor: pointer; }
.nl2sql-w .w-chip:hover { border-color: var(--nl2sql-primary); color: var(--nl2sql-primary); }
.nl2sql-w .w-intro { padding: 16px; background: var(--nl2sql-soft);
  border: 1px dashed var(--nl2sql-line); border-radius: 8px; font-size: 13px; }
.nl2sql-w .w-intro b { display: block; margin-bottom: 4px; }
.nl2sql-w .w-steps { display: flex; gap: 4px; margin: 10px 0; flex-wrap: wrap; }
.nl2sql-w .w-step { font-size: 11px; color: var(--nl2sql-sub);
  border: 1px solid var(--nl2sql-line); border-radius: 999px; padding: 2px 9px; }
.nl2sql-w .w-step.on { color: var(--nl2sql-primary); border-color: var(--nl2sql-primary); background: var(--nl2sql-soft); }

.nl2sql-w .w-answer { background: var(--nl2sql-soft); border: 1px solid var(--nl2sql-line);
  border-radius: 8px; padding: 11px 13px; font-size: 13.5px; }
.nl2sql-w .w-answer.streaming .w-a-text::after { content: ""; display: inline-block;
  width: 5px; height: 13px; margin-left: 2px; vertical-align: -2px;
  background: var(--nl2sql-primary); animation: nl2sqlBlink 1s steps(2,start) infinite; }
@keyframes nl2sqlBlink { to { visibility: hidden; } }
.nl2sql-w .w-muted { color: var(--nl2sql-sub); }
.nl2sql-w .w-caliber { margin-top: 7px; font-size: 12px; color: var(--nl2sql-sub); }
.nl2sql-w .w-meta { margin-top: 9px; padding-top: 8px; border-top: 1px dashed var(--nl2sql-line);
  display: flex; flex-wrap: wrap; gap: 10px; font-size: 12px; color: var(--nl2sql-sub); }
.nl2sql-w .w-meta b { color: var(--nl2sql-text); font-weight: 600; }
.nl2sql-w .w-viznote { font-size: 12px; color: var(--nl2sql-sub); margin: 8px 0; }
.nl2sql-w .w-empty { padding: 14px; background: var(--nl2sql-soft); border-radius: 6px; }
.nl2sql-w .w-empty-warn { background: #fff7e8; border: 1px solid #fde68a; color: #8a5b00; }
.nl2sql-w .w-kpi-card { padding: 16px 18px; background: var(--nl2sql-soft); border-radius: 6px; margin-top: 10px; }
.nl2sql-w .w-kpi-num { font-size: 32px; font-weight: 700; font-variant-numeric: tabular-nums; line-height: 1.2; }
.nl2sql-w .w-kpi-lbl { margin-top: 5px; font-size: 12.5px; }
.nl2sql-w .w-kpi-cal { margin-top: 3px; font-size: 11.5px; color: var(--nl2sql-sub); }
.nl2sql-w .w-list-card { padding: 13px 14px; background: var(--nl2sql-soft); border-radius: 4px; margin-top: 10px; }
.nl2sql-w .w-list-title { font-weight: 600; font-size: 13px; margin-bottom: 8px; }
.nl2sql-w .w-list-chips { display: flex; flex-wrap: wrap; gap: 6px; }
.nl2sql-w .w-list-chips .tag { font-size: 12px; background: var(--nl2sql-soft);
  color: var(--nl2sql-primary); border: 1px solid var(--nl2sql-line);
  border-radius: 999px; padding: 3px 10px; }
.nl2sql-w .w-chartbox { margin-top: 6px; max-width: 560px; }
.nl2sql-w .w-chartbox svg { width: 100%; height: auto; display: block; }
.nl2sql-w .w-resbar { display: flex; align-items: center; justify-content: space-between; margin: 12px 0 6px; }
.nl2sql-w .w-ptitle { font-weight: 600; font-size: 13px; }
.nl2sql-w .w-scroll { overflow: auto; max-height: 220px; }
.nl2sql-w table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.nl2sql-w th, .nl2sql-w td { text-align: left; padding: 6px 7px;
  border-bottom: 1px solid var(--nl2sql-line); white-space: nowrap; }
.nl2sql-w th { color: var(--nl2sql-sub); font-weight: 500; font-size: 12px; }
.nl2sql-w td.num, .nl2sql-w th.num { text-align: right; font-variant-numeric: tabular-nums; }
.nl2sql-w .w-clarify { margin-top: 10px; padding: 11px; background: var(--nl2sql-soft);
  border: 1px solid var(--nl2sql-line); border-radius: 8px; }
.nl2sql-w .w-cq { margin-bottom: 10px; }
.nl2sql-w .w-cq .q-text { font-weight: 600; font-size: 12.5px; margin-bottom: 5px; }
.nl2sql-w .w-cq .opt { display: inline-block; border: 1px solid var(--nl2sql-line);
  background: var(--nl2sql-surface); color: var(--nl2sql-text); border-radius: 999px;
  padding: 3px 10px; margin: 0 6px 5px 0; font-size: 12px; cursor: pointer; }
.nl2sql-w .w-cq .opt:hover, .nl2sql-w .w-cq .opt.on { border-color: var(--nl2sql-primary); color: var(--nl2sql-primary); }
.nl2sql-w .w-clarify .ctip { font-size: 11.5px; color: var(--nl2sql-sub); }
.nl2sql-w .w-fb { display: flex; gap: 6px; align-items: center; margin-top: 11px; flex-wrap: wrap; }
.nl2sql-w .w-fb button { padding: 3px 9px; font-size: 11.5px; }
@media (max-width: 480px) {
  .nl2sql-w .w-fab { right: 16px; bottom: 16px; }
  .nl2sql-w .w-fab-label { display: none; }
  .nl2sql-w .w-panel { right: 12px; left: 12px; width: auto; bottom: 82px; height: calc(100vh - 100px); }
}

/* ── 内联形态（B/C）：面板长在页面流里，不浮、不固定高度。
      特异性高于上面的 @media，移动端同样生效，顺序无关。 ── */
.nl2sql-w.w-inline { display: block; }
.nl2sql-w.w-inline .w-fab, .nl2sql-w.w-inline .w-fab-label { display: none; }
.nl2sql-w.w-inline .w-panel { position: static; right: auto; bottom: auto; left: auto;
  width: 100%; height: auto; max-height: none;
  box-shadow: 0 1px 3px rgba(16,32,64,.10); }
.nl2sql-w.w-inline .w-panel.is-open { transform: none; }
.nl2sql-w.w-inline .w-body { max-height: none; overflow: visible; }
.nl2sql-w.w-inline .w-scroll { max-height: 320px; }
.nl2sql-w.w-inline .w-chartbox svg { max-height: 260px; }
/* 整页形态（mode:'full'）：面板撑满容器，答案区可滚动，输入区固定在底部 */
.nl2sql-w.w-full .w-panel { height: min(760px, calc(100vh - 150px)); }
.nl2sql-w.w-full .w-body { overflow-y: auto; max-height: none; }
.nl2sql-w.w-full .w-answer { font-size: 14.5px; }
.nl2sql-w.w-full .w-scroll { max-height: 420px; }
`;

  var THEME_MAP = {
    primary: "--nl2sql-primary", surface: "--nl2sql-surface", text: "--nl2sql-text",
    sub: "--nl2sql-sub", line: "--nl2sql-line", soft: "--nl2sql-soft",
    grid: "--nl2sql-grid", radius: "--nl2sql-radius", width: "--nl2sql-width",
    font: "--nl2sql-font", zIndex: "--nl2sql-z"
  };

  /* 纯函数（无状态，可复用） */

  function esc(v) {
    return String(v == null ? "" : v).replace(/[&<>"]/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c];
    });
  }
  function truncate(s, n) { s = String(s == null ? "" : s); return s.length > n ? s.slice(0, n) + "…" : s; }
  function axisLabel(s) {
    s = String(s == null ? "" : s);
    var mon = /^\d{4}-(\d{2})$/.exec(s);
    if (mon) return Number(mon[1]) + "月";
    if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return s.slice(5);
    return truncate(s, 8);
  }
  /** null=— / ''=（空） / 千分位 / 最多 2 位小数 */
  function fullNum(v) {
    if (v === null || v === undefined) return "—";
    if (v === "") return "（空）";
    var n = Number(v);
    if (isNaN(n)) return String(v);
    var s = Number.isInteger(n) ? String(n) : String(Math.round(n * 100) / 100);
    var parts = s.split("."), i = parts[0], d = parts[1];
    var sign = i.charAt(0) === "-" ? "-" : "";
    var abs = sign ? i.slice(1) : i;
    return sign + abs.replace(/\B(?=(\d{3})+(?!\d))/g, ",") + (d ? "." + d : "");
  }
  function shortNum(v) {
    var n = Number(v);
    if (isNaN(n)) return "—";
    var a = Math.abs(n);
    if (a >= 1e8) return (Math.round(n / 1e8 * 100) / 100) + "亿";
    if (a >= 1e4) return (Math.round(n / 1e4 * 100) / 100) + "万";
    return fullNum(n);
  }

  function metricColsOf(r) { return (r.metricCols || []).filter(Boolean); }
  function dimColsOf(r) {
    var m = metricColsOf(r);
    return (r.columns || []).filter(function (c) { return m.indexOf(c) < 0; });
  }

  /** 七态判定：docs/35 §11.2；图类型只认 vizHint.kind，不看列名 */
  function decide(result) {
    var cols = result.columns || [], rows = result.rows || [];
    var metricCols = metricColsOf(result).filter(function (c) { return cols.indexOf(c) >= 0; });
    var dimCols = cols.filter(function (c) { return metricCols.indexOf(c) < 0; });
    var hint = result.vizHint || null;
    if (!rows.length) return { view: "V0", kind: "none", reason: "没有符合条件的记录" };
    if (!metricCols.length) return { view: "V7", kind: "list", reason: "" };
    var allNull = rows.every(function (r) {
      return metricCols.every(function (c) { return r[c] === null || r[c] === undefined; });
    });
    if (allNull) return { view: "V0", kind: "none", reason: "没有符合条件的记录" };
    if (!dimCols.length && rows.length === 1) return { view: "V1", kind: "kpi", reason: "" };
    if (hint && hint.kind === "none") return { view: "V6", kind: "none", reason: hint.reason || "这个结果不方便画成图" };
    if (dimCols.length >= 2) return { view: "V6", kind: "none", reason: "按 " + dimCols.length + " 个维度交叉分组，一维图表表达不了" };
    if (!dimCols.length) return { view: "V6", kind: "none", reason: "结果只有指标列，没有可对比的维度" };
    var dim = dimCols[0];
    var uniq = new Set(rows.map(function (r) { return String(r[dim] == null ? "" : r[dim]); }));
    if (uniq.size < 2) {
      var name = (result.labels && result.labels[dim]) || dim;
      return { view: "V6", kind: "none", reason: "「" + name + "」只有 1 个取值，没有对比可画" };
    }
    if (hint && hint.kind === "donut") return { view: "V3", kind: "donut", reason: "" };
    if (hint && hint.kind === "line") return { view: "V4", kind: "line", reason: "" };
    return { view: "V2", kind: "bar", reason: "" };
  }

  function conditionsText(d) {
    var bits = [], labels = d.labels || {};
    // 平台 /ask 响应里的字段叫 timeRangeText；早期 SDK 读的是 timeText，
    // 于是浮窗"时间范围"永远不显示，而自绘示例显示 —— 同一份数据两种效果。
    // 两个名字都认，新接入方不用记哪个才对。
    var tr = d.timeRangeText || d.timeText;
    if (tr) bits.push("时间范围：" + tr);
    ((d.ir && d.ir.filters) || []).forEach(function (f) { bits.push(labels[f.field] || f.field); });
    return bits.length ? "已应用的条件：" + bits.join("；") : "这次没有加时间或筛选条件";
  }

  function renderTable(d) {
    var cols = d.columns || [], labels = d.labels || {}, dims = dimColsOf(d);
    var head = cols.map(function (c) {
      return "<th" + (dims.indexOf(c) < 0 ? ' class="num"' : "") + ">" + esc(labels[c] || c) + "</th>";
    }).join("");
    var rows = (d.rows || []).slice(0, 200).map(function (r) {
      return "<tr>" + cols.map(function (c) {
        return "<td" + (dims.indexOf(c) < 0 ? ' class="num"' : "") + ">" + esc(fullNum(r[c])) + "</td>";
      }).join("") + "</tr>";
    }).join("");
    var more = (d.rows || []).length > 200 ? '<div class="w-sub">只渲染前 200 行</div>' : "";
    return '<div class="w-resbar"><span class="w-ptitle">查询结果</span></div>'
      + '<div class="w-scroll"><table><thead><tr>' + head + '</tr></thead><tbody>' + rows + '</tbody></table></div>' + more;
  }

  var CHART = { barMax: 12, lineMax: 36, w: 360, h: 200, pad: { l: 44, r: 12, t: 12, b: 34 } };

  function cartesianSvg(kind, xs, ys, dimLabel, metLabel) {
    var w = CHART.w, h = CHART.h, pad = CHART.pad;
    var plotW = w - pad.l - pad.r, plotH = h - pad.t - pad.b;
    var max = Math.max.apply(null, ys.concat([0])) || 1;
    var n = xs.length;
    var x = function (i) { return pad.l + (n <= 1 ? plotW / 2 : (i * plotW) / (n - 1)); };
    var y = function (v) { return pad.t + plotH - (v / max) * plotH; };
    var ticks = "";
    for (var g = 0; g <= 4; g++) {
      var gy = pad.t + plotH - (g / 4) * plotH;
      ticks += '<line x1="' + pad.l + '" y1="' + gy + '" x2="' + (pad.l + plotW) + '" y2="' + gy
        + '" stroke="var(--nl2sql-grid)" stroke-width="1" opacity=".18"/>'
        + '<text x="' + (pad.l - 5) + '" y="' + (gy + 3.5) + '" text-anchor="end" font-size="10" fill="currentColor" opacity=".65">'
        + shortNum((max / 4) * g) + "</text>";
    }
    var body = "";
    if (kind === "line") {
      var pts = ys.map(function (v, i) { return x(i) + "," + y(v); }).join(" ");
      body = '<polyline points="' + pts + '" fill="none" stroke="var(--nl2sql-primary)" stroke-width="2"/>'
        + ys.map(function (v, i) {
          return '<circle cx="' + x(i) + '" cy="' + y(v) + '" r="2.6" fill="var(--nl2sql-primary)"/>';
        }).join("");
    } else {
      var bw = Math.min(34, (plotW / Math.max(n, 1)) * 0.6);
      body = ys.map(function (v, i) {
        return '<rect x="' + (x(i) - bw / 2) + '" y="' + y(v) + '" width="' + bw
          + '" height="' + (pad.t + plotH - y(v)) + '" rx="2" fill="var(--nl2sql-primary)"/>';
      }).join("");
    }
    var step = Math.max(1, Math.ceil(n / 8)), xlabels = "";
    for (var i = 0; i < n; i += step) {
      xlabels += '<text x="' + x(i) + '" y="' + (h - 14) + '" text-anchor="middle" font-size="10" fill="currentColor" opacity=".75">'
        + esc(axisLabel(xs[i])) + "</text>";
    }
    return '<svg viewBox="0 0 ' + w + " " + h + '" role="img" aria-label="'
      + esc(dimLabel + " / " + metLabel) + '">' + ticks
      + '<line x1="' + pad.l + '" y1="' + (pad.t + plotH) + '" x2="' + (pad.l + plotW)
      + '" y2="' + (pad.t + plotH) + '" stroke="var(--nl2sql-grid)" opacity=".45"/>' + body + xlabels + "</svg>";
  }

  function donutSvg(vals, xs) {
    var w = 330, h = 200, cx = 108, cy = 100, R = 76, r = 46;
    var total = vals.reduce(function (a, b) { return a + b; }, 0) || 1;
    var colors = ["#1f6feb", "#2e9b5f", "#d98b1a", "#d64545", "#7b61d6", "#17a2b8", "#e87b3e", "#5f7d95"];
    var angle = -Math.PI / 2, segs = "", arcs = [];
    vals.forEach(function (v, i) {
      var a = (v / total) * Math.PI * 2;
      var x1 = cx + R * Math.cos(angle), y1 = cy + R * Math.sin(angle);
      var x2 = cx + R * Math.cos(angle + a), y2 = cy + R * Math.sin(angle + a);
      var large = a > Math.PI ? 1 : 0, color = colors[i % colors.length];
      segs += '<path d="M' + x1 + "," + y1 + " A" + R + "," + R + " 0 " + large + " 1 " + x2 + "," + y2
        + " L" + (cx + r * Math.cos(angle + a)) + "," + (cy + r * Math.sin(angle + a))
        + " A" + r + "," + r + " 0 " + large + " 0 " + (cx + r * Math.cos(angle)) + ","
        + (cy + r * Math.sin(angle)) + ' Z" fill="' + color + '"/>';
      arcs.push({ label: xs[i], pct: (v / total) * 100, color: color });
      angle += a;
    });
    var legend = "";
    arcs.slice(0, 8).forEach(function (a, i) {
      legend += '<g transform="translate(198,' + (22 + i * 21) + ')">'
        + '<rect width="10" height="10" rx="2" fill="' + a.color + '"/>'
        + '<text x="15" y="9.5" font-size="10.5" fill="currentColor" opacity=".75">'
        + esc(truncate(a.label, 7)) + " " + a.pct.toFixed(1) + "%</text></g>";
    });
    return '<svg viewBox="0 0 ' + w + " " + h + '" role="img" aria-label="占比环形图">' + segs + legend + "</svg>";
  }

  function renderChart(d, decision) {
    var rows = d.rows || [], dim = dimColsOf(d)[0], metric = metricColsOf(d)[0];
    var labels = d.labels || {};
    var limit = decision.kind === "line" ? CHART.lineMax : CHART.barMax;
    var sliced = rows.slice(0, limit), hidden = rows.length - sliced.length;
    var xs = sliced.map(function (r) { return r[dim] == null ? "" : String(r[dim]); });
    var ys = sliced.map(function (r) { var n = Number(r[metric]); return isNaN(n) ? 0 : n; });
    var svg = decision.kind === "donut" ? donutSvg(ys, xs)
      : cartesianSvg(decision.kind, xs, ys, labels[dim] || dim, labels[metric] || metric);
    var note = hidden > 0
      ? '<div class="w-viznote">共 ' + rows.length + " 项，图里只画前 " + limit + " 项，完整数据见表格</div>" : "";
    return svg + note;
  }

  function resultHtml(d) {
    var decision = decide(d);
    if (decision.view === "V0") {
      // "空"有三种含义，文案不能混：
      //   empty   → 查了，范围内确实没数据（正常结果，不是错误）
      //   refused → 问题答不了（原因写在 answer 里）
      //   其余    → 有数据但全为 null / 条件过严
      var st = d.status;
      var title = st === "refused" ? "这个问题暂时答不了"
        : st === "empty" ? "这个范围里没有数据"
          : "没有符合条件的记录";
      return '<div class="w-empty' + (st === "refused" ? " w-empty-warn" : "") + '">'
        + '<div style="font-weight:600;margin-bottom:3px">' + esc(title) + '</div>'
        + '<div class="w-sub">' + esc(conditionsText(d)) + "</div></div>";
    }
    if (decision.view === "V7") {
      var dim = d.columns[0];
      var vals = (d.rows || []).map(function (r) { return r[dim]; })
        .filter(function (v) { return v !== null && v !== undefined; });
      return '<div class="w-list-card"><div class="w-list-title">' + esc((d.labels && d.labels[dim]) || dim)
        + " · 共 " + vals.length + ' 个</div><div class="w-list-chips">'
        + vals.map(function (v) { return '<span class="tag">' + esc(v) + "</span>"; }).join("") + "</div></div>";
    }
    if (decision.view === "V1") {
      var m = metricColsOf(d)[0], v = (d.rows[0] || {})[m];
      return '<div class="w-kpi-card"><div class="w-kpi-num">' + fullNum(v) + "</div>"
        + '<div class="w-kpi-lbl">' + esc((d.labels && d.labels[m]) || m) + "</div>"
        + (d.caliber ? '<div class="w-kpi-cal">' + esc(d.caliber) + "</div>" : "") + "</div>";
    }
    if (decision.view === "V6") {
      return '<div class="w-viznote">为什么没画图：' + esc(decision.reason) + "</div>" + renderTable(d);
    }
    return '<div class="w-chartbox">' + renderChart(d, decision) + "</div>" + renderTable(d);
  }

  function metaHtml(d) {
    var bits = [];
    if (d.caliber) bits.push("<span>口径：<b>" + esc(d.caliber) + "</b></span>");
    var tr = d.timeRangeText || d.timeText;
    if (tr) bits.push("<span>时间范围：<b>" + esc(tr) + "</b></span>");
    if (d.rowCount != null) bits.push("<span>结果行数：<b>" + d.rowCount + "</b></span>");
    return bits.join("");
  }

  /** 错误文案：只认代理给的 { error, hint, stage }，没有 token 概念 */
  function describe(status, body) {
    var msg = (body && body.error) || "";
    var hint = (body && body.hint) || "";
    if (status === 401) return "登录状态已失效，请刷新页面（代理侧 token 需要重换）";
    if (status === 403) return "没有访问权限（403）：" + (hint || msg);
    if (status === 404) return "业务域不存在或已停用（404）";
    if (status === 429) return "请求太频繁（429），稍后再试";
    if (body && body.stage === "UNSUPPORTED") return msg || "这个问题暂时答不了";
    return (body && body.stage ? "[" + body.stage + "] " : "") + (msg || "请求失败（HTTP " + status + "）")
      + (hint ? " —— " + hint : "");
  }

  /**
   * 把 rows 从二维数组转成对象数组。
   *
   * ## 为什么需要这一步
   *
   * 平台下发的 `rows` 是 `[[值1, 值2], ...]`（二维数组），这是有意的设计：
   * 列序就是 SELECT 顺序，业务上有意义；而 Map 不保证顺序，且同名别名
   * （`select a.x, b.x`）会互相覆盖，静默少一列。
   *
   * 但下游所有渲染代码都是按对象取值写的（`r[c]`、`r[dim]`、`row[col]`）——
   * 二维数组上取字符串键永远是 undefined。
   *
   * 后果很难看：`allNull` 恒为 true → 判成"没有符合条件的记录"，
   * 而答案文本明明写着"共 21 组"。**同一屏自相矛盾**，且不报任何错。
   *
   * 幂等：已经是对象数组就原样返回（第三方可能自己转过）。
   *
   * ⚠ 这个函数**必须留在顶层**。它曾经被写进 ask() 的 for 循环里（语法合法、
   * 浮窗能跑），于是 mountInline/render 调它时报 "normalizeRows is not defined"
   * —— 只有第三方按文档用 render() 时才会炸，自测浮窗永远发现不了。
   */
  function normalizeRows(d) {
    if (!d || !d.rows || !d.rows.length) return d;
    if (!Array.isArray(d.rows[0])) return d;   // 已是对象数组
    var cols = d.columns || [];
    var out = Object.assign({}, d);
    out.rows = d.rows.map(function (r) {
      var o = {};
      for (var i = 0; i < cols.length; i++) {
        o[cols[i]] = i < r.length ? r[i] : null;
      }
      return o;
    });
    return out;
  }

  /* ================================================================= 挂载 */

  var DOM = `
<button class="w-fab" data-w="fab" aria-label="打开问一问" aria-expanded="false" title="问一问">
  <svg class="w-ic-chat" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d="M21 11.5a8.4 8.4 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.4 8.4 0 0 1-3.8-.9L3 21l1.9-5.7a8.4 8.4 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.4 8.4 0 0 1 3.8-.9h.5a8.5 8.5 0 0 1 8 8v.5z"/>
  </svg>
  <svg class="w-ic-close" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" aria-hidden="true"><path d="M18 6 6 18M6 6l12 12"/></svg>
  <span class="w-dot"></span>
</button>
<span class="w-fab-label">有数据问题？问一问</span>
<section class="w-panel" data-w="panel" role="dialog" aria-label="问一问" aria-hidden="true">
  <header class="w-head">
    <div class="w-head-txt"><b data-w="title">问一问</b><span data-w="welcome">数据问答助手</span></div>
    <button class="w-icon" data-w="close" title="收起" aria-label="收起">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
        stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>
    </button>
  </header>
  <div class="w-body" data-w="body">
    <div data-w="banner" class="w-banner err"></div>
    <div class="w-chips" data-w="chips"></div>
    <div class="w-intro" data-w="intro"></div>
    <div class="w-steps" data-w="steps"></div>
    <div data-w="result" hidden>
      <div class="w-answer" data-w="answerBox">
        <div class="w-a-text" data-w="answerText"></div>
        <div class="w-caliber" data-w="caliberText"></div>
        <div class="w-meta" data-w="metaText"></div>
      </div>
      <div data-w="vizArea"></div>
      <div class="w-fb" data-w="fbRow" hidden>
        <span class="w-sub">这条答案：</span>
        <button class="w-ghost" data-verdict="GOOD">有用</button>
        <button class="w-ghost" data-verdict="WRONG_ANSWER">答错了</button>
        <button class="w-ghost" data-verdict="WRONG_CALIBER">口径不对</button>
        <button class="w-ghost" data-verdict="TOO_SLOW">太慢</button>
        <span class="w-sub" data-w="fbDone"></span>
      </div>
    </div>
  </div>
  <footer class="w-foot">
    <textarea data-w="question" placeholder="例如：今年订单总额"></textarea>
    <div class="w-foot-row">
      <span class="w-sub w-hint" data-w="askHint"></span>
      <button class="w-ghost" data-w="btnStop" hidden>停止</button>
      <button data-w="btnAsk">提问</button>
    </div>
  </footer>
</section>`;

  function ensureStyle(doc) {
    // 第三方若自己托管了 nl2sql-widget.css（link 带同名 data 属性），SDK 就不再注入
    if (doc.querySelector("style[data-nl2sql-widget-style], link[data-nl2sql-widget-style]")) return;
    var el = doc.createElement("style");
    el.setAttribute("data-nl2sql-widget-style", "");
    el.textContent = STYLE;
    (doc.head || doc.documentElement).appendChild(el);
  }

  function mount(options) {
    return createInstance(options, { inline: false });
  }

  /**
   * 形态 B/C：内联组件。
   * 与浮窗用同一个 DOM、同一个 ask()、同一个渲染内核，区别只有两点：
   *   1. 面板长在 container 里（position:static），不是右下角浮层
   *   2. Enter 直接提交（Shift+Enter 换行），因为此时是页面级输入框
   * mode:'full' 时面板撑高，适合"从菜单点进来的独立问答页"。
   */
  function mountInline(options) {
    return createInstance(options, { inline: true });
  }

  /** 选择器字符串或元素，统一成元素 */
  function resolveHost(c) {
    if (!c) return null;
    if (typeof c === "string") return global.document.querySelector(c);
    return c.nodeType === 1 ? c : null;
  }

  function createInstance(options, inst) {
    var inline = !!(inst && inst.inline);
    var cfg = Object.assign({
      endpoint: "", title: "问一问", welcome: "数据问答助手",
      placeholder: "例如：今年订单总额", userRef: "",
      position: "bottom-right", autoOpen: false, theme: null,
      container: null, mode: "inline", submitOnEnter: inline, showHeader: true
    }, options || {});

    if (!cfg.endpoint) throw new Error("Nl2SqlWidget: 缺少 endpoint（第三方服务端代理地址）");
    var base = cfg.endpoint.replace(/\/$/, "");
    var doc = global.document;
    var host = inline ? resolveHost(cfg.container) : null;
    if (inline && !host) {
      throw new Error("Nl2SqlWidget.mountInline: 缺少 container（容器元素或 CSS 选择器）");
    }

    ensureStyle(doc);

    var root = doc.createElement("div");
    if (inline) {
      root.className = "nl2sql-w w-inline" + (cfg.mode === "full" ? " w-full" : "");
      root.innerHTML = DOM;
      host.appendChild(root);
      // 内联没有"打开/收起"，面板常开；aria 同步成 false，读屏不会当成隐藏内容
      var panelEl = root.querySelector('[data-w="panel"]');
      panelEl.classList.add("is-open");
      panelEl.setAttribute("aria-hidden", "false");
      if (!cfg.showHeader) {
        var headEl = root.querySelector(".w-head");
        if (headEl) headEl.style.display = "none";
      }
      // 内联没有"收起"这件事，close() 是空操作 —— 那就不能留一个点了没反应的 ×。
      // "看得见但没用"的按钮比没有按钮更糟，用户会以为功能坏了。
      var closeEl = root.querySelector('[data-w="close"]');
      if (closeEl) closeEl.style.display = "none";
    } else {
      root.className = "nl2sql-w" + (cfg.position === "bottom-left" ? " pos-left" : "");
      root.innerHTML = DOM;
      doc.body.appendChild(root);
    }

    var q = function (name) { return root.querySelector('[data-w="' + name + '"]'); };
    var listeners = {};
    var state = {
      profile: null, ready: false, lastQueryLogId: null, ctl: null,
      destroyed: false, clar: {}
    };

    function emit(name, payload) {
      (listeners[name] || []).forEach(function (fn) {
        try { fn(payload); } catch (e) { /* 回调异常不影响组件 */ }
      });
    }
    function showError(m) { var b = q("banner"); b.className = "w-banner err show"; b.textContent = m; }
    function clearBanner() { var b = q("banner"); b.className = "w-banner"; b.textContent = ""; }

    function setTheme(theme) {
      if (!theme) return;
      Object.keys(theme).forEach(function (k) {
        var varName = k.indexOf("--") === 0 ? k : THEME_MAP[k];
        if (varName) root.style.setProperty(varName, theme[k]);
      });
      return apiInstance;
    }

    /* ── 请求：只跟代理说话，SDK 不碰 token / secret / Authorization ── */
    function reqHeaders(extra) {
      var h = Object.assign({}, extra || {});
      // 生产应由代理从会话注入 X-User-Ref；这里仅演示允许显式传，值不可信
      if (cfg.userRef) h["X-User-Ref"] = cfg.userRef;
      return h;
    }
    function parseBody(text) {
      try { return text ? JSON.parse(text) : {}; } catch (e) { return { error: text.slice(0, 200) }; }
    }

    async function loadProfile() {
      if (state.destroyed) return;
      var res;
      try {
        res = await fetch(base + "/profile", { headers: reqHeaders() });
      } catch (e) {
        if (state.destroyed) return;
        showError("连不上问答服务：" + (e && e.message ? e.message : e));
        emit("error", { stage: "profile", message: "network" });
        return;
      }
      if (state.destroyed) return;
      var text = await res.text(), body = parseBody(text);
      if (!res.ok) {
        showError(describe(res.status, body));
        emit("error", { stage: "profile", status: res.status, body: body });
        return;
      }
      var p = body.data || body;
      state.profile = p;
      state.ready = true;
      clearBanner();
      var ui = p.ui || {};
      q("title").textContent = ui.title || cfg.title;
      q("welcome").textContent = ui.welcome || cfg.welcome;
      q("question").placeholder = ui.placeholder || cfg.placeholder;
      var tips = p.suggestions || [];
      q("chips").innerHTML = tips.map(function (s) {
        return '<span class="w-chip" data-q="' + esc(s) + '">' + esc(s) + "</span>";
      }).join("");
      q("intro").innerHTML = "<b>" + esc(ui.welcome || cfg.welcome) + "</b>"
        + (tips.length ? "试试上面的推荐问句，或在下面直接输入一句话。" : "在下面直接输入一句话就能查数。")
        + '<br /><span class="w-sub">Ctrl / ⌘ + Enter 也可以直接提问</span>';
      q("btnAsk").disabled = false;
      q("question").disabled = false;
      emit("ready", p);
    }

    /* ── 浮窗开关（内联形态下是 no-op，只保留事件语义） ── */
    function open() {
      if (state.destroyed) return apiInstance;
      if (!inline) {
        q("panel").classList.add("is-open");
        q("fab").classList.add("is-open");
        q("panel").setAttribute("aria-hidden", "false");
        q("fab").setAttribute("aria-expanded", "true");
      }
      if (!state.ready) loadProfile();   // 代理晚启动 / 首次失败，点开时重试
      emit("open");
      return apiInstance;
    }
    function close() {
      if (state.destroyed) return apiInstance;
      if (!inline) {
        q("panel").classList.remove("is-open");
        q("fab").classList.remove("is-open");
        q("panel").setAttribute("aria-hidden", "true");
        q("fab").setAttribute("aria-expanded", "false");
      }
      emit("close");
      return apiInstance;
    }
    function toggle() {
      if (inline) return apiInstance;        // 内联没有收起态，调用是安全的空操作
      return q("panel").classList.contains("is-open") ? close() : open();
    }

    /* ── 流式问答 ── */
    function setSteps(stage) {
      var order = ["recall", "ir", "validate", "sql", "result", "answer"];
      var cn = { recall: "召回", ir: "理解", validate: "校验", sql: "编译", result: "出结果", answer: "完成" };
      var idx = order.indexOf(stage);
      q("steps").innerHTML = order.map(function (s, i) {
        return '<span class="w-step' + (i <= idx ? " on" : "") + '">' + cn[s] + "</span>";
      }).join("");
    }
    function stop() { if (state.ctl) { state.ctl.abort(); state.ctl = null; } }

    function onDone(p) {
      if (p.answer) q("answerText").textContent = p.answer;
      if (p.queryLogId) state.lastQueryLogId = p.queryLogId;
      setSteps("answer");
      // 是否显示反馈行，判两件事：
      //   1. 拿到 queryLogId —— 没有它就无法定位"评的是哪一条"，
      //      显示按钮也是白点（sendFeedback 会直接返回）
      //   2. 令牌有 feedback:write 权限 —— 平台按 scope 授权，
      //      profile.scope 是空格分隔串
      //
      // 原来这里读 state.profile.features.feedback，而平台 profile **从来没有
      // features 字段**（OpenApiProfileDTO 只有 scope），于是 canFb 恒 false、
      // 反馈行永远隐藏。表现为"反馈功能不存在"，而不是"点了没反应"。
      var canFb = !!(state.lastQueryLogId && hasScope("feedback:write"));
      q("fbRow").hidden = !canFb;
      emit("ask:done", { queryLogId: state.lastQueryLogId, answer: p.answer || "" });
    }

    /** profile.scope 是空格分隔串（"ask:query ask:stream feedback:write"） */
    function hasScope(name) {
      var s = state.profile && state.profile.scope;
      if (!s) return false;
      return (" " + s + " ").indexOf(" " + name + " ") >= 0;
    }

    function renderClarify(p) {
      q("answerText").textContent = p.summary || "需要先补充一点信息";
      var qs = p.questions || [];
      q("vizArea").innerHTML = '<div class="w-clarify">'
        + qs.map(function (qq, qi) {
          var opts = (qq.options || []).map(function (o) {
            return '<span class="opt" data-qi="' + qi + '" data-v="' + esc(o.label) + '">' + esc(o.label) + "</span>";
          }).join("");
          return '<div class="w-cq"><div class="q-text">' + esc(qq.text) + "</div><div>" + opts + "</div></div>";
        }).join("")
        + '<div class="ctip">补充后点「按补充重问」：平台不提供续答接口，把补充内容写进问题重新问一次。</div>'
        + '<div style="margin-top:8px"><button class="w-ghost" data-w="btnClarify">按补充重问</button></div></div>';
      q("vizArea").querySelectorAll(".opt").forEach(function (el) {
        el.addEventListener("click", function () {
          state.clar[el.getAttribute("data-qi")] = el.getAttribute("data-v");
          el.parentElement.querySelectorAll(".opt").forEach(function (o) { o.classList.remove("on"); });
          el.classList.add("on");
        });
      });
      var btn = q("btnClarify");
      if (btn) btn.addEventListener("click", function () {
        var picked = qs.map(function (qq, qi) {
          return state.clar[qi] ? (qq.text + "→" + state.clar[qi]) : "";
        }).filter(Boolean);
        if (!picked.length) return;
        q("question").value = q("question").value.trim() + "（补充：" + picked.join("；") + "）";
        ask(q("question").value);
      });
    }

    async function ask(question) {
      if (state.destroyed) return;
      var text = question == null ? q("question").value.trim() : String(question).trim();
      if (!text) { q("askHint").textContent = "先写一句问句"; return; }
      if (!state.ready) { showError("问答服务还没就绪，稍等或点开重试"); return; }
      q("question").value = text;

      stop();
      q("askHint").textContent = "查询中…";
      q("btnAsk").disabled = true;
      q("btnStop").hidden = false;
      q("intro").hidden = true;
      q("result").hidden = false;
      q("answerBox").classList.add("streaming");
      q("answerText").innerHTML = '<span class="w-muted">正在生成答案…</span>';
      q("caliberText").textContent = "";
      q("metaText").innerHTML = "";
      q("vizArea").innerHTML = "";
      q("steps").innerHTML = "";
      q("fbRow").hidden = true;
      q("fbDone").textContent = "";
      state.lastQueryLogId = null;
      state.clar = {};
      clearBanner();
      emit("ask:start", { question: text });

      var controller = new AbortController();
      state.ctl = controller;
      var answerBuf = "", result = null;

      try {
        var res = await fetch(base + "/ask/stream?question=" + encodeURIComponent(text), {
          headers: reqHeaders({ Accept: "text/event-stream" }), signal: controller.signal
        });
        if (!res.ok) {
          var errText = await res.text();
          throw { status: res.status, body: parseBody(errText) };
        }
        var reader = res.body.getReader(), dec = new TextDecoder();
        var buf = "", ev = null;
        for (;;) {
          var chunk = await reader.read();
          if (chunk.done) break;
          buf += dec.decode(chunk.value, { stream: true });
          var lines = buf.split("\n"); buf = lines.pop();
          for (var li = 0; li < lines.length; li++) {
            var line = lines[li].replace(/\r$/, "");
            if (line.indexOf("event:") === 0) ev = line.slice(6).trim();
            else if (line.indexOf("data:") === 0) {
              var p;
              try { p = JSON.parse(line.slice(5).trim()); } catch (e) { continue; }
              if (ev === "delta") { answerBuf += p.text || ""; q("answerText").textContent = answerBuf; }
              else if (ev === "done") onDone(p);
              else if (ev === "fail") throw { status: 0, body: { error: p.message, stage: p.stage, hint: p.hint } };
              else if (ev === "clarify") renderClarify(p);
              else if (ev === "stage") {
                setSteps(p.stage);
                if (p.stage === "result" && p.detail && p.detail.hidden !== true) {
                  result = normalizeRows(p.detail);
                  q("vizArea").innerHTML = resultHtml(result);
                  q("metaText").innerHTML = metaHtml(result);
                }
              }
            }
          }
        }
        if (!q("answerText").textContent && !result) {
          throw { status: 0, body: { error: "连接中断，没有收到完整结果" } };
        }
      } catch (e) {
        if (e && e.name === "AbortError") return;
        q("answerText").textContent = "";
        var status = e && e.status != null ? e.status : 0;
        var body = (e && e.body) || { error: e && e.message ? e.message : String(e) };
        var msg = describe(status, body);
        showError(msg);
        emit("ask:fail", { status: status, message: msg });
      } finally {
        // 连续提问时旧流被 abort，它的 finally 晚于新流启动；只有持有当前 controller 的那次才能复位
        if (state.ctl === controller) {
          state.ctl = null;
          q("answerBox").classList.remove("streaming");
          q("btnAsk").disabled = false;
          q("btnStop").hidden = true;
          q("askHint").textContent = "";
        }
      }
    }

    async function sendFeedback(verdict) {
      // 没有 queryLogId 就给用户一句明确的话，不要静默 return。
      //
      // 原来这里是 `if (!state.lastQueryLogId) return;` —— 点了完全没反应，
      // 不报错、不发请求、界面无变化。第三方接入时这是最难受的一类缺陷：
      // 他们没法判断是"按钮没绑事件"还是"请求失败了"。
      // 现在至少能一眼看出是"这条答案没有 id、无法反馈"。
      if (!state.lastQueryLogId) {
        q("fbDone").textContent = "这条答案暂不支持反馈";
        return;
      }
      try {
        var res = await fetch(base + "/feedback", {
          method: "POST",
          headers: reqHeaders({ "Content-Type": "application/json" }),
          body: JSON.stringify({ queryLogId: state.lastQueryLogId, verdict: verdict })
        });
        q("fbDone").textContent = res.ok ? "已记录，谢谢" : "反馈失败";
      } catch (e) { q("fbDone").textContent = "反馈失败"; }
    }

    /* ── 事件绑定（具名函数，destroy 时逐一解绑） ── */
    function onFab() { toggle(); }
    function onClose() { close(); }
    function onAsk() { ask(); }
    function onStop() { stop(); }
    function onKeydown(ev) {
      if (ev.key === "Escape" && q("panel").classList.contains("is-open")) close();
    }
    function onInputKey(ev) {
      if ((ev.metaKey || ev.ctrlKey) && ev.key === "Enter") { ask(); return; }
      // 内联形态是页面级输入框，用户预期 Enter 提交。
      // isComposing 必须判：中文输入法按 Enter 是"上屏候选词"，不判会把半个问句发出去。
      if (inline && cfg.submitOnEnter && ev.key === "Enter" && !ev.shiftKey
        && !ev.isComposing && ev.keyCode !== 229) {
        ev.preventDefault();
        ask();
      }
    }
    function onChips(ev) {
      var c = ev.target.closest ? ev.target.closest(".w-chip") : null;
      if (c) { q("question").value = c.getAttribute("data-q"); q("question").focus(); }
    }
    function onFeedback(ev) {
      var b = ev.target.closest ? ev.target.closest("button[data-verdict]") : null;
      if (b) sendFeedback(b.getAttribute("data-verdict"));
    }

    q("fab").addEventListener("click", onFab);
    q("close").addEventListener("click", onClose);
    q("btnAsk").addEventListener("click", onAsk);
    q("btnStop").addEventListener("click", onStop);
    q("question").addEventListener("keydown", onInputKey);
    q("chips").addEventListener("click", onChips);
    q("fbRow").addEventListener("click", onFeedback);
    doc.addEventListener("keydown", onKeydown);

    // 初始态：没 ready 前禁用提问
    q("btnAsk").disabled = true;
    q("question").disabled = true;
    q("intro").innerHTML = "<b>" + esc(cfg.welcome) + "</b>正在连接问答服务…";

    function destroy() {
      if (state.destroyed) return;
      state.destroyed = true;
      stop();
      q("fab").removeEventListener("click", onFab);
      q("close").removeEventListener("click", onClose);
      q("btnAsk").removeEventListener("click", onAsk);
      q("btnStop").removeEventListener("click", onStop);
      q("question").removeEventListener("keydown", onInputKey);
      q("chips").removeEventListener("click", onChips);
      q("fbRow").removeEventListener("click", onFeedback);
      doc.removeEventListener("keydown", onKeydown);
      root.remove();
      // 没有其它实例了就把注入的样式一起撤掉，别在宿主页面留垃圾
      if (!doc.querySelector(".nl2sql-w")) {
        var st = doc.querySelector("style[data-nl2sql-widget-style]");
        if (st) st.remove();
      }
      emit("destroy");
      listeners = {};
    }

    var apiInstance = {
      version: VERSION,
      mode: inline ? (cfg.mode === "full" ? "full" : "inline") : "widget",
      open: open, close: close, toggle: toggle, destroy: destroy,
      ask: ask, setTheme: setTheme,
      on: function (name, cb) {
        (listeners[name] = listeners[name] || []).push(cb);
        return apiInstance;
      },
      isReady: function () { return state.ready; },
      el: root
    };

    if (cfg.theme) setTheme(cfg.theme);
    loadProfile();          // 挂载即拉 /profile，用户点开时通常已 ready
    if (!inline && cfg.autoOpen) open();
    return apiInstance;
  }

  /**
   * 只画一条结果 —— 给"外壳完全自绘"的接入方（形态 B 的第二种做法）。
   *
   * 为什么不建议接入方自己拼表格：七态判定（KPI/条形/折线/环形/清单/表/空）、
   * 图类型只认 vizHint、千分位、空结果文案、时间范围，全都有坑。
   * 用这个函数，你只负责输入框和布局，结果区域跟浮窗一模一样。
   *
   *   const d = await (await fetch(ep + '/ask', {...})).json();
   *   Nl2SqlWidget.render('#result', d, { feedback: true, onFeedback: post });
   *
   * opts.feedback=true 时渲染四个反馈按钮，onFeedback(verdict, d) 里自己调 /feedback；
   * d.queryLogId 为空时不渲染按钮（点了也无法定位"评的是哪一条"）。
   */
  function render(container, result, opts) {
    var doc = global.document;
    var host = resolveHost(container);
    if (!host) throw new Error("Nl2SqlWidget.render: container 无效");
    if (!result) return host;
    ensureStyle(doc);
    host.classList.add("nl2sql-w", "w-render");

    var d = normalizeRows(result);
    var o = opts || {};
    var html = '<div class="w-answer"><div class="w-a-text">' + esc(d.answer || "") + "</div>"
      + (d.caliber ? '<div class="w-caliber">' + esc(d.caliber) + "</div>" : "")
      + '<div class="w-meta">' + metaHtml(d) + "</div></div>"
      + '<div class="w-vizArea">' + resultHtml(d) + "</div>";

    if (o.feedback && d.queryLogId) {
      html += '<div class="w-fb"><span class="w-sub">这条答案：</span>'
        + '<button class="w-ghost" data-verdict="GOOD">有用</button>'
        + '<button class="w-ghost" data-verdict="WRONG_ANSWER">答错了</button>'
        + '<button class="w-ghost" data-verdict="WRONG_CALIBER">口径不对</button>'
        + '<button class="w-ghost" data-verdict="TOO_SLOW">太慢</button></div>';
    }
    host.innerHTML = html;

    if (o.feedback && typeof o.onFeedback === "function") {
      host.querySelectorAll("button[data-verdict]").forEach(function (b) {
        b.addEventListener("click", function () {
          o.onFeedback(b.getAttribute("data-verdict"), d);
        });
      });
    }
    return host;
  }

  global.Nl2SqlWidget = {
    version: VERSION,
    mount: mount,            // A 浮窗
    mountInline: mountInline, // B 内联 / C 整页（mode:'full'）
    render: render,          // 只画一条结果
    describe: describe,      // 错误文案（{error,hint,stage} → 人话）
    decide: decide           // 七态判定（要自己画图时用同一套规则）
  };
})(typeof window !== "undefined" ? window : this);
