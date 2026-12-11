"""Windows local benchmark launcher. Run from the repository root after Maven packaging."""
import argparse
import os
import secrets
import subprocess
import sys
import time
import uuid
from pathlib import Path

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
sys.path.insert(0,str(HERE.parent))
from check_clean_install import wait_http

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--pause-demo",action="store_true",help="Stop and restore running airline-phase1 containers.")
    p.add_argument("--scenarios",default="booking,search",help="Comma-separated: booking, search, isolation, saga, gateway.")
    p.add_argument("--results",default="results.json",help="File name for the measurements, next to this script.")
    args=p.parse_args()
    project="airline-bench-"+uuid.uuid4().hex[:10]
    env=dict(os.environ,AIRLINE_CHECK_PROJECT=project,AIRLINE_PHASE2_SECRET=secrets.token_urlsafe(64),PAYMENT_MODE="simulated",
             RAZORPAY_KEY_ID="",RAZORPAY_KEY_SECRET="",RAZORPAY_WEBHOOK_SECRET="",
             AIRLINE_BENCH_SCENARIOS=args.scenarios,AIRLINE_BENCH_RESULTS=args.results)
    def run(cmd, capture=False):
        return subprocess.run(cmd,cwd=ROOT,env=env,check=True,text=True,stdout=subprocess.PIPE if capture else None)
    original=run(["docker","ps","--filter","label=com.docker.compose.project=airline-phase1","--format","{{.Names}}"],True).stdout.split()
    if original and not args.pause_demo:
        raise SystemExit("Existing demo is running. Use --pause-demo to release its ports and memory.")
    compose=["docker","compose","-p",project]
    phase1=compose+["-f","compose.phase1.yaml"]
    full=compose+[x for n in range(1,7) for x in ("-f",f"compose.phase{n}.yaml")]
    print("Isolated benchmark project:",project,flush=True)
    try:
        if original: run(["docker","stop",*original])
        run(phase1+["up","-d"])
        for port in (15002,15004,15005): wait_http(f"http://127.0.0.1:{port}/",True)
        run([sys.executable,"demo/seed.py"])
        run(full+["up","-d"])
        wait_http("http://127.0.0.1:15080/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-15")
        run([sys.executable,"-u",str(HERE/"measure.py")])
    finally:
        try:
            run(full+["down","--volumes","--remove-orphans"])
        finally:
            db=[name for name in original if name.endswith(("-db-1",))]
            if db:
                run(["docker","start",*db])
                for _ in range(90):
                    if set(run(["docker","inspect","--format","{{.State.Health.Status}}",*db],True).stdout.split())=={"healthy"}: break
                    time.sleep(2)
            apps=[name for name in original if name not in db]
            if apps: run(["docker","start",*apps])
            if "airline-phase1-gateway-1" in original and "airline-phase1-flight-1" in original:
                wait_http("http://127.0.0.1:15080/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-15")
if __name__=="__main__": main()

