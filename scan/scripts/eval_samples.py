#!/usr/bin/env python3
"""Evaluate eit-scan results against the sample ground truth.

Standalone: Python 3 standard library only, does NOT import the eitscan package.  It reads
`samples/manifest.json` (ids + gt_dims_cm) and any number of `result.json` files produced by
the pipeline (server runs under `runs/<job_id>/result.json`, or the CLI output dir), matches
each result to a sample, and compares `dims_cm` with `gt_dims_cm` in two ways:

  axis-aware : w vs w, d vs d, h vs h  (both sides define h = vertical extent, w = longer
               footprint side, d = shorter footprint side)
  sorted     : the three predicted extents sorted descending vs. the three GT extents sorted
               descending (robust to a w/d swap or a wrong up-axis)

and reports a global scale factor (geometric mean of GT/pred) that reveals metric-scale errors.

A result is matched to a sample (first rule that hits wins):
  1. result["sample_id"]  2. the sample id appears in result["input"]["name"], result["label"]
  or the run directory name  3. result["gt_dims_cm"] equals a sample's GT (within 0.05 cm)
  4. --map job_id=sample_id on the command line.

Usage:
  python scripts/eval_samples.py                         # runs/**/result.json vs samples/manifest.json
  python scripts/eval_samples.py --runs runs --out samples/eval.md
  python scripts/eval_samples.py runs/abc/result.json runs/def/result.json
  python scripts/eval_samples.py --process-cmd "uv run python -m eitscan.cli process {video} --out {out}"
        # first runs the project CLI (as a subprocess, nothing imported) for every sample into
        # runs/eval-<id>/, then evaluates.
Exit status is 0, or 2 with --fail-above PCT when the mean sorted error exceeds PCT.
"""
import argparse
import datetime as dt
import json
import math
import re
import shlex
import statistics
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROJECT = HERE.parent
DIMS = ("w", "d", "h")


def load_json(path):
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)


def find_results(paths):
    out = []
    for p in paths:
        p = Path(p)
        if p.is_file():
            out.append(p)
        elif p.is_dir():
            out.extend(sorted(p.rglob("result.json")))
    # de-duplicate, keep order
    seen, uniq = set(), []
    for p in out:
        rp = p.resolve()
        if rp not in seen:
            seen.add(rp)
            uniq.append(p)
    return uniq


def dims_ok(d):
    return isinstance(d, dict) and all(isinstance(d.get(k), (int, float)) and d[k] > 0 for k in DIMS)


def match_sample(result, run_dir, samples, overrides):
    job_id = str(result.get("job_id") or run_dir.name)
    if job_id in overrides:
        return overrides[job_id]
    sid = result.get("sample_id")
    if sid in samples:
        return sid
    hay = " ".join(
        str(x) for x in [
            (result.get("input") or {}).get("name", ""),
            (result.get("input") or {}).get("path", ""),
            result.get("label", ""),
            run_dir.name,
        ]
    ).lower()
    # longest ids first so "chair-10" is not shadowed by "chair-1"; word-boundary match so that
    # "chair-1" matches "chair-1/video.mp4" or "scan_chair-1-second" but not "chair-10"
    for cand in sorted(samples, key=len, reverse=True):
        if re.search(r"(?<![a-z0-9])" + re.escape(cand.lower()) + r"(?![a-z0-9])", hay):
            return cand
    gt = result.get("gt_dims_cm")
    if dims_ok(gt):
        for cand, s in samples.items():
            g = s["gt_dims_cm"]
            if all(abs(float(gt[k]) - float(g[k])) <= 0.05 for k in DIMS):
                return cand
    return None


def pct(pred, gt):
    return 100.0 * (pred - gt) / gt


def evaluate(pred, gt):
    axis = {k: pct(float(pred[k]), float(gt[k])) for k in DIMS}
    ps = sorted((float(pred[k]) for k in DIMS), reverse=True)
    gs = sorted((float(gt[k]) for k in DIMS), reverse=True)
    srt = [pct(p, g) for p, g in zip(ps, gs)]
    scale = math.exp(sum(math.log(g / p) for p, g in zip(ps, gs)) / 3.0)
    return {
        "axis_pct": axis,
        "axis_mean_abs_pct": statistics.mean(abs(v) for v in axis.values()),
        "sorted_pct": srt,
        "sorted_mean_abs_pct": statistics.mean(abs(v) for v in srt),
        "sorted_max_abs_pct": max(abs(v) for v in srt),
        "scale_gt_over_pred": scale,
        "pred_sorted": ps,
        "gt_sorted": gs,
    }


def fmt_dims(d):
    return "x".join(f"{float(d[k]):.1f}" for k in DIMS)


def fmt_pcts(vals):
    return " / ".join(f"{v:+.1f}" for v in vals)


def run_process_cmd(template, samples, samples_dir, runs_dir):
    produced = []
    for sid, s in samples.items():
        video = (samples_dir / s["video"]).resolve()
        out = (runs_dir / f"eval-{sid}").resolve()
        cmd = template.format(video=shlex.quote(str(video)), out=shlex.quote(str(out)), id=sid)
        print(f"[process] {cmd}", flush=True)
        r = subprocess.run(cmd, shell=True, cwd=str(PROJECT))
        if r.returncode != 0:
            print(f"[process] FAILED ({r.returncode}) for {sid}", file=sys.stderr)
        rj = out / "result.json"
        if rj.exists():
            produced.append(rj)
    return produced


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("paths", nargs="*", help="result.json files or directories to scan (default: --runs)")
    ap.add_argument("--runs", default=str(PROJECT / "runs"), help="directory scanned recursively for result.json")
    ap.add_argument("--samples", default=str(PROJECT / "samples"), help="samples dir containing manifest.json")
    ap.add_argument("--out", default=None, help="markdown report path (default: <samples>/eval.md; '-' = none)")
    ap.add_argument("--json", default=None, help="also write the per-run metrics as JSON here")
    ap.add_argument("--map", action="append", default=[], metavar="JOB_ID=SAMPLE_ID", help="force a run->sample match")
    ap.add_argument("--all-runs", action="store_true", help="summarise all matched runs, not only the latest per sample")
    ap.add_argument("--process-cmd", default=None,
                    help="shell template run per sample before evaluating; placeholders {video} {out} {id}")
    ap.add_argument("--fail-above", type=float, default=None, help="exit 2 if mean sorted abs error %% exceeds this")
    args = ap.parse_args()

    samples_dir = Path(args.samples)
    manifest_path = samples_dir / "manifest.json"
    if not manifest_path.exists():
        sys.exit(f"manifest not found: {manifest_path}")
    manifest = load_json(manifest_path)
    samples = {s["id"]: s for s in manifest.get("samples", []) if dims_ok(s.get("gt_dims_cm"))}
    if not samples:
        sys.exit("manifest has no samples with gt_dims_cm")

    overrides = {}
    for m in args.map:
        if "=" in m:
            k, v = m.split("=", 1)
            overrides[k.strip()] = v.strip()

    runs_dir = Path(args.runs)
    produced = run_process_cmd(args.process_cmd, samples, samples_dir, runs_dir) if args.process_cmd else []
    result_files = find_results(args.paths or [runs_dir]) + produced
    result_files = find_results(result_files)  # de-dup

    rows, unmatched, skipped = [], [], []
    for rf in result_files:
        try:
            res = load_json(rf)
        except Exception as e:  # noqa: BLE001
            skipped.append((rf, f"unreadable: {e}"))
            continue
        run_dir = rf.parent
        if res.get("status", "done") != "done" or not dims_ok(res.get("dims_cm")):
            skipped.append((rf, f"status={res.get('status')!r}, dims_cm={res.get('dims_cm')!r}"))
            continue
        sid = match_sample(res, run_dir, samples, overrides)
        if sid is None:
            unmatched.append((rf, res))
            continue
        gt = samples[sid]["gt_dims_cm"]
        ev = evaluate(res["dims_cm"], gt)
        created = res.get("created") or dt.datetime.fromtimestamp(rf.stat().st_mtime).isoformat(timespec="seconds")
        timing = res.get("timing_s") or {}
        rows.append({
            "sample": sid,
            "job_id": str(res.get("job_id") or run_dir.name),
            "created": created,
            "path": str(rf),
            "pred": {k: float(res["dims_cm"][k]) for k in DIMS},
            "gt": {k: float(gt[k]) for k in DIMS},
            "scale_source": res.get("scale_source"),
            "n_frames_used": (res.get("input") or {}).get("n_frames_used"),
            "n_points": res.get("n_points"),
            "total_s": timing.get("total"),
            "warnings": res.get("warnings") or [],
            **ev,
        })

    rows.sort(key=lambda r: (r["sample"], r["created"]))
    latest = {}
    for r in rows:
        latest[r["sample"]] = r  # sorted by created -> last wins
    summary_rows = rows if args.all_runs else list(latest.values())

    # ---------- console table ----------
    hdr = f"{'sample':<10} {'job':<14} {'pred WxDxH cm':<18} {'GT WxDxH cm':<18} {'axis err % w/d/h':<22} {'sorted err % L/M/S':<22} {'mean|%| ax/srt':<15} {'scale':<6} {'src':<12} {'fr':>3} {'s':>6}"
    print(hdr)
    print("-" * len(hdr))
    for r in rows:
        print(
            f"{r['sample']:<10} {r['job_id'][:14]:<14} {fmt_dims(r['pred']):<18} {fmt_dims(r['gt']):<18} "
            f"{fmt_pcts(r['axis_pct'].values()):<22} {fmt_pcts(r['sorted_pct']):<22} "
            f"{r['axis_mean_abs_pct']:>6.1f} / {r['sorted_mean_abs_pct']:<5.1f} {r['scale_gt_over_pred']:<6.3f} "
            f"{str(r['scale_source'])[:12]:<12} {str(r['n_frames_used'] or ''):>3} {('%.1f' % r['total_s']) if isinstance(r['total_s'], (int, float)) else '':>6}"
        )
    if not rows:
        print("(no matched results)")

    def mean_or_nan(vals):
        vals = list(vals)
        return statistics.mean(vals) if vals else float("nan")

    m_axis = mean_or_nan(r["axis_mean_abs_pct"] for r in summary_rows)
    m_sorted = mean_or_nan(r["sorted_mean_abs_pct"] for r in summary_rows)
    med_sorted = statistics.median([r["sorted_mean_abs_pct"] for r in summary_rows]) if summary_rows else float("nan")
    within10 = sum(1 for r in summary_rows if r["sorted_max_abs_pct"] <= 10.0)
    within20 = sum(1 for r in summary_rows if r["sorted_max_abs_pct"] <= 20.0)
    print()
    print(f"results found: {len(result_files)}  matched: {len(rows)}  unmatched: {len(unmatched)}  skipped: {len(skipped)}  "
          f"samples with a run: {len(latest)}/{len(samples)}")
    if summary_rows:
        print(f"{'all runs' if args.all_runs else 'latest run per sample'}: mean |err| axis-aware = {m_axis:.1f} %, "
              f"sorted = {m_sorted:.1f} % (median {med_sorted:.1f} %); all three dims within 10 %: {within10}/{len(summary_rows)}, "
              f"within 20 %: {within20}/{len(summary_rows)}")
    for rf, why in skipped:
        print(f"skipped {rf}: {why}")
    for rf, res in unmatched:
        print(f"unmatched {rf}: input={((res.get('input') or {}).get('name'))!r} dims={res.get('dims_cm')} "
              f"(use --map {res.get('job_id') or rf.parent.name}=<sample_id>)")

    # ---------- markdown report ----------
    out = args.out
    if out is None:
        out = samples_dir / "eval.md"
    if str(out) != "-":
        now = dt.datetime.now().isoformat(timespec="seconds")
        lines = [
            f"# Sample evaluation ({now})",
            "",
            f"Manifest: `{manifest_path}` ({len(samples)} samples with GT). Results scanned: {len(result_files)} "
            f"(`{args.runs}`), matched {len(rows)}, unmatched {len(unmatched)}, skipped {len(skipped)}.",
            "",
            "Errors are `(pred - GT) / GT` in %. *Axis-aware* compares w/d/h directly (h = vertical, w = longer footprint side). "
            "*Sorted* compares the three extents sorted largest to smallest (L/M/S), which forgives a w/d swap or a wrong up-axis. "
            "*Scale* is the geometric mean of GT/pred over the sorted extents (1.000 = perfect metric scale; >1 means the prediction is too small).",
            "",
            "| Sample | Job | Created | Pred W x D x H (cm) | GT W x D x H (cm) | Axis err % (w/d/h) | Sorted err % (L/M/S) | Mean abs % (axis / sorted) | Scale GT/pred | Scale source | Frames | Points | Total s |",
            "|---|---|---|---|---|---|---|---|---|---|---|---|---|",
        ]
        for r in rows:
            lines.append(
                f"| {r['sample']} | `{r['job_id'][:16]}` | {r['created'][:19]} | {fmt_dims(r['pred'])} | {fmt_dims(r['gt'])} | "
                f"{fmt_pcts(r['axis_pct'].values())} | {fmt_pcts(r['sorted_pct'])} | "
                f"{r['axis_mean_abs_pct']:.1f} / {r['sorted_mean_abs_pct']:.1f} | {r['scale_gt_over_pred']:.3f} | "
                f"{r['scale_source'] or ''} | {r['n_frames_used'] or ''} | {r['n_points'] or ''} | "
                f"{('%.1f' % r['total_s']) if isinstance(r['total_s'], (int, float)) else ''} |"
            )
        if not rows:
            lines.append("| (no matched results) | | | | | | | | | | | | |")
        lines += ["", "## Summary", ""]
        if summary_rows:
            lines += [
                f"- Basis: {'all matched runs' if args.all_runs else 'latest run per sample'} ({len(summary_rows)} runs, {len(latest)}/{len(samples)} samples covered).",
                f"- Mean absolute error, axis-aware: **{m_axis:.1f} %**; sorted: **{m_sorted:.1f} %** (median {med_sorted:.1f} %).",
                f"- Runs with all three dims within 10 %: {within10}/{len(summary_rows)}; within 20 %: {within20}/{len(summary_rows)}.",
            ]
            missing = [sid for sid in samples if sid not in latest]
            if missing:
                lines.append(f"- Samples without a run: {', '.join(missing)}.")
        else:
            lines.append("- No results matched any sample.")
        warn_rows = [r for r in rows if r["warnings"]]
        if warn_rows:
            lines += ["", "## Pipeline warnings", ""]
            for r in warn_rows:
                lines.append(f"- {r['sample']} `{r['job_id'][:16]}`: " + "; ".join(str(w) for w in r["warnings"]))
        if unmatched or skipped:
            lines += ["", "## Not evaluated", ""]
            for rf, res in unmatched:
                lines.append(f"- unmatched `{rf}` (input `{(res.get('input') or {}).get('name')}`, dims {res.get('dims_cm')}) — pass `--map {res.get('job_id') or rf.parent.name}=<sample_id>`")
            for rf, why in skipped:
                lines.append(f"- skipped `{rf}`: {why}")
        lines += ["", "Ground truth: Google Objectron human-annotated 3D boxes (see `samples/README.md`); treat GT as accurate to roughly +-2-5 cm.", ""]
        Path(out).parent.mkdir(parents=True, exist_ok=True)
        Path(out).write_text("\n".join(lines), encoding="utf-8")
        print(f"\nwrote {out}")

    if args.json:
        Path(args.json).write_text(json.dumps({"rows": rows, "unmatched": [str(rf) for rf, _ in unmatched],
                                               "skipped": [str(rf) for rf, _ in skipped]}, indent=1), encoding="utf-8")
        print(f"wrote {args.json}")

    if args.fail_above is not None and summary_rows and m_sorted > args.fail_above:
        sys.exit(2)


if __name__ == "__main__":
    main()
