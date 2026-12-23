#!/usr/bin/env python3
"""Runs the SAT planner and HSP (PDDL4J, A*) on the benchmarks and writes the
measures to results/results.csv (only the standard library is needed).

Each run is a separate JVM, with the same memory and time limits for both
planners. The runtime is the "total time" displayed by PDDL4J for both planners:
parsing + encoding + searching (without the start of the JVM). The makespan is
the number of actions of the plan. The plans are kept in results/plans/.

Simultaneous runs slow each other down (up to +65% measured on 4 cores). So the
parallel runs are only used to find the problems that are not solved, with a time
limit 1.5 times larger; every solved problem is then measured again, alone.

Runs already present in the CSV file are skipped, so an interrupted benchmark
can be resumed (use --fresh to start again from zero).

    python scripts/benchmark.py --timeout 30
"""
import argparse
import csv
import math
import os
import re
import signal
import subprocess
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CLASSES = ROOT / "classes" / "benchmark"
DOMAINS = ["blocksworld", "depots", "gripper", "logistics"]
PLANNERS = {
    "HSP": ["fr.uga.pddl4j.planners.statespace.HSP"],
    "SAT": ["fr.uga.pddl4j.examples.sat.SAT", "--no-validation"],
}
# Time limit of the parallel runs / time limit of the measures
SCREENING_MARGIN = 1.5
FIELDS = ["domain", "problem", "planner", "status", "runtime_s", "makespan",
          "wall_s", "timeout_s", "heap"]
# A line of a plan: "03: ( move rooma roomb) [0]"
ACTION = re.compile(r"^\d+: \(\s*(.+?)\s*\) \[\d+\]", re.M)
TOTAL = re.compile(r"([\d.,]+) seconds total time")


def seconds(text):
    """Reads a time displayed by Java: "0.11", "0,11" (French) or "1,234.56"."""
    whole, _, decimals = text.replace(",", ".").rpartition(".")
    return float(f"{whole.replace('.', '')}.{decimals}")


def compile_planner():
    """Compiles the SAT planner into classes/benchmark/, with an empty replacement of the
    memory measure of PDDL4J (see scripts/nojol)."""
    sources = [str(p) for folder in ("src", "scripts/nojol")
               for p in (ROOT / folder).rglob("*.java")]
    subprocess.run(["javac", "-d", str(CLASSES), "-cp",
                    str(ROOT / "lib" / "*"), *sources], check=True)


def kill_tree(process):
    """Kills a process and its children: on Windows, "java" may be a launcher that
    starts the real JVM in another process."""
    if os.name == "nt":
        subprocess.run(["taskkill", "/F", "/T", "/PID", str(process.pid)],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    else:
        os.killpg(process.pid, signal.SIGKILL)


def run(planner, domain, problem, timeout, heap):
    """Solves one problem with one planner and returns the row of the CSV file."""
    folder = ROOT / "benchmarks" / domain
    classpath = os.pathsep.join([str(CLASSES), str(ROOT / "lib" / "*")])
    command = ["java", f"-Xmx{heap}", "-XX:+UseSerialGC",
               "-cp", classpath, *PLANNERS[planner],
               str(folder / "domain.pddl"), str(folder / f"{problem}.pddl"),
               "-t", str(math.ceil(timeout))]
    begin = time.perf_counter()
    process = subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True,
                               encoding="utf-8", errors="replace",
                               start_new_session=os.name != "nt")
    try:
        # The margin covers the start of the JVM
        output, _ = process.communicate(timeout=timeout + 3)
    except subprocess.TimeoutExpired:
        kill_tree(process)
        process.communicate()
        output = None
    wall = time.perf_counter() - begin

    runtime = makespan = ""
    if output is None:
        status = "timeout"
    elif "found plan as follows" in output and TOTAL.search(output):
        runtime = seconds(TOTAL.search(output).group(1))
        actions = ACTION.findall(output)
        makespan = len(actions)
        status = "solved"
        if runtime > timeout:
            status, runtime, makespan = "timeout", "", ""
        else:
            plan = ROOT / "results" / "plans" / f"{domain}-{problem}-{planner}.plan"
            plan.write_text("".join(f"({a})\n" for a in actions), encoding="utf-8")
    elif "OutOfMemoryError" in output or "out of memory" in output.lower():
        status = "memory"
    elif wall >= timeout * 0.95 or "Timeout" in output:
        status = "timeout"
    else:
        status = "error"
        print(f"--- {planner} {domain} {problem}\n{output[-1500:]}", flush=True)
    return dict(zip(FIELDS, [domain, problem, planner, status, runtime, makespan,
                             round(wall, 2), timeout, heap]))


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--timeout", type=int, default=30, help="seconds per run")
    parser.add_argument("--heap", default="3g", help="maximum Java heap per run")
    parser.add_argument("--jobs", type=int, default=2,
                        help="simultaneous runs to find the failures (1: no such phase)")
    parser.add_argument("--domains", nargs="+", default=DOMAINS, choices=DOMAINS)
    parser.add_argument("--problems", nargs="+", help="e.g. p01 p02 (default: all)")
    parser.add_argument("--output", type=Path, default=ROOT / "results" / "results.csv")
    parser.add_argument("--fresh", action="store_true", help="forget previous results")
    args = parser.parse_args()

    compile_planner()
    (ROOT / "results" / "plans").mkdir(parents=True, exist_ok=True)
    done = set()
    if args.output.exists() and not args.fresh:
        with args.output.open(newline="") as f:
            for r in csv.DictReader(f):
                if (r["timeout_s"], r["heap"]) != (str(args.timeout), args.heap):
                    parser.error("the CSV file was made with other limits: use --fresh")
                done.add((r["domain"], r["problem"], r["planner"]))

    tasks = [(planner, domain, path.stem)
             for domain in args.domains
             for path in sorted((ROOT / "benchmarks" / domain).glob("p*.pddl"))
             for planner in PLANNERS
             if (not args.problems or path.stem in args.problems)
             and (domain, path.stem, planner) not in done]

    lock = threading.Lock()
    with args.output.open("a" if done else "w", newline="") as f:
        writer = csv.DictWriter(f, FIELDS)
        if not done:
            writer.writeheader()

        def save(row):
            row["timeout_s"] = args.timeout
            with lock:
                writer.writerow(row)
                f.flush()
                print(f"{row['domain']:12} {row['problem']} {row['planner']} "
                      f"{row['status']:8} {row['runtime_s']!s:>6} s  "
                      f"makespan {row['makespan']}", flush=True)

        def screen(task):
            row = run(*task, args.timeout * SCREENING_MARGIN, args.heap)
            if row["status"] == "solved":
                return task
            save(row)
            return None

        # Phase 1: several runs at the same time, only to find the failures
        if args.jobs > 1:
            with ThreadPoolExecutor(args.jobs) as pool:
                tasks = [task for task in pool.map(screen, tasks) if task]
            print(f"--- {len(tasks)} runs to measure one by one", flush=True)
        # Phase 2: the measures, one run at a time
        for task in tasks:
            save(run(*task, args.timeout, args.heap))


if __name__ == "__main__":
    main()
