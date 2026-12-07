"""Build from source and run acceptance on fresh, project-scoped Docker volumes."""
import os
import secrets
import shutil
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
CHECKS = ("access", "fleet", "fares", "reservations", "payments", "cancellations",
          "tickets", "search_cache", "seat_inventory")

def stage(dest):
    for name in ("pom.xml", "common-lib", "cloud", "services", "frontend", "demo"):
        src = ROOT / name
        if src.is_dir():
            shutil.copytree(src, dest/name, ignore=shutil.ignore_patterns(
                "target", "node_modules", "dist", ".env*", ".idea", ".git", "__pycache__", "*.log"))
        else:
            shutil.copy2(src, dest/name)
    for src in ROOT.glob("compose.phase*.yaml"):
        shutil.copy2(src, dest/src.name)

def wait_http(url, accept_missing=False):
    deadline = time.monotonic()+240
    while time.monotonic()<deadline:
        try:
            with urlopen(url, timeout=4) as response:
                if response.status==200: return
        except HTTPError as error:
            if accept_missing and error.code==404: return
        except (URLError,TimeoutError,ConnectionError):
            pass
        time.sleep(2)
    raise RuntimeError("Startup timed out for "+url)

def main():
    project = "airline-check-"+uuid.uuid4().hex[:12]
    env = dict(os.environ, AIRLINE_CHECK_PROJECT=project, AIRLINE_PHASE2_SECRET=secrets.token_urlsafe(64),
               PAYMENT_MODE="simulated", RAZORPAY_KEY_ID="", RAZORPAY_KEY_SECRET="", RAZORPAY_WEBHOOK_SECRET="")
    with tempfile.TemporaryDirectory(prefix="airline-check-",dir=ROOT.parent) as temp:
        dest = Path(temp).resolve()
        env["npm_config_cache"] = str(dest/"npm-cache")
        stage(dest)
        def run(cmd):
            subprocess.run(cmd, cwd=dest, env=env, check=True)
        compose=["docker","compose","-p",project]
        phase1=compose+["-f","compose.phase1.yaml"]
        full=compose+[arg for n in range(1,7) for arg in ("-f",f"compose.phase{n}.yaml")]
        maven=shutil.which("mvn")
        npm=shutil.which("npm.cmd" if os.name=="nt" else "npm")
        print("Building fresh source copy for",project,flush=True)
        run([maven,"-q","-DskipTests","package"])
        run([maven,"-q","-pl","services/payment-service","-am","-Dtest=RazorpayWebhookTest",
             "-Dsurefire.failIfNoSpecifiedTests=false","test"])
        run([npm,"--prefix","frontend","ci","--no-audit","--no-fund"])
        run([npm,"--prefix","frontend","run","build"])
        try:
            run(phase1+["up","-d"])
            for port in (15002,15004,15005):
                wait_http(f"http://127.0.0.1:{port}/",accept_missing=True)
            run([sys.executable,"demo/seed.py"])
            run([sys.executable,"demo/check_search.py"])
            run(full+["up","-d"])
            wait_http("http://127.0.0.1:15080/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-15")
            for check in CHECKS:
                print("Checking",check,flush=True)
                run([sys.executable,f"demo/check_{check}.py"])
            print("PASS: clean build, seed, portal build and full local booking regression.",flush=True)
        finally:
            run(full+["down","--volumes","--remove-orphans"])

if __name__=="__main__":
    main()

