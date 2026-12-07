"""Closed-loop HTTP benchmarks. All destructive fixture writes require a generated benchmark project."""
import collections
import concurrent.futures
import datetime as dt
import http.client
import threading
import json
import math
import os
import platform
import random
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
sys.path.insert(0,str(HERE.parent))
from check_access import BASE, call, principal
from local_stack import container_name
from check_clean_install import wait_http

PROJECT=os.environ.get("AIRLINE_CHECK_PROJECT","")
REPORT={"booking":[],"search":[]}
def docker(*args,stdin=None):
    return subprocess.check_output(["docker",*args],input=stdin,text=True,cwd=ROOT).strip()

def sql(domain,statement):
    host="db" if domain=="flight" else "reservations-db"
    return docker("exec","-i","-e","MYSQL_PWD=local_"+domain,container_name(host),"mysql","-N",
                  "-udemo_"+domain,"demo_"+domain,stdin=statement)

def redis(*args):
    return docker("exec",container_name("search-cache"),"redis-cli","--raw",*args)

def save():
    (HERE/"results.json").write_text(json.dumps(REPORT,indent=2)+"\n",encoding="utf-8")

def batch(items,concurrency,task):
    def timed(item):
        start=time.perf_counter()
        try:
            status,value=task(item)
        except HTTPError as e:
            status,value=e.code,None
            e.close()
        except (OSError,ValueError) as e:
            status,value=type(e).__name__,str(e)
        return status,(time.perf_counter()-start)*1000,value
    start=time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
        rows=list(pool.map(timed,items))
    return rows,time.perf_counter()-start

def quantile(rows,pct):
    if not rows: return None
    return round(sorted(rows)[math.ceil(len(rows)*pct)-1],2)

def booking():
    owner=principal(1)
    tokens=[principal() for _ in range(50)]
    flight=call("GET","/api/flights/airline",200,token=owner)["content"][0]["id"]
    for rnd in range(4):
        departure=call("POST","/api/flight-instances",201,dict(flightId=flight,fareUsd=189,
                departureDateTime="2027-12-19T09:00:00",arrivalDateTime="2027-12-19T15:00:00"),owner)["id"]
        sql("inventory",f"INSERT INTO stock(flight_id,capacity) VALUES ({int(departure)},10)")
        jobs=[(tokens[i%50],str(uuid.uuid4())) for i in range(500 if rnd else 150)]
        def send(job):
            token,key=job
            req=Request(BASE+"/api/bookings",json.dumps({"flightId":departure}).encode(),
                {"Content-Type":"application/json","Authorization":"Bearer "+token,"Idempotency-Key":key})
            with urlopen(req,timeout=30) as res:
                trip=json.load(res)
                return res.status,trip["id"] if trip["state"]=="HELD" else None
        rows,elapsed=batch(jobs,50,send)
        wins=[(job,row[2]) for job,row in zip(jobs,rows) if row[0]==200 and row[2]]
        replay=wins*5
        retries,_=batch(replay,50,lambda pair:send(pair[0]))
        identical=sum(r[0]==200 and r[2]==expected for r,(_,expected) in zip(retries,replay))
        count,keys,held=map(int,sql("booking",f"SELECT COUNT(*),COUNT(DISTINCT user_id,request_key),SUM(state='HELD') FROM booking WHERE flight_id={departure}").split())
        accepted=int(sql("inventory",f"SELECT COUNT(*) FROM seat_hold WHERE flight_id={departure} AND accepted"))
        statuses=dict(collections.Counter(str(r[0]) for r in rows))
        result=dict(round=rnd,attempts=len(jobs),workers=50,capacity=10,statuses=statuses,
                    db_bookings=count,db_distinct_keys=keys,db_held=held,inventory_accepted=accepted,
                    duplicate_rows=count-keys,oversold=max(0,held-10,accepted-10),replays=len(replay),
                    same_booking=identical,seconds=round(elapsed,3),
                    held_p95_ms=quantile([r[1] for r in rows if r[0]==200],.95),
                    rejected_p95_ms=quantile([r[1] for r in rows if r[0]==409],.95))
        print("booking",result,flush=True)
        if rnd: REPORT["booking"].append(result); save()
        if (held != 10 or accepted != held or len(wins) != held or count != keys or
                count != len(jobs) or statuses != {"200":10,"409":len(jobs)-10} or identical != len(replay)):
            raise RuntimeError(f"Unexpected booking outcomes: {result}")

def seed_catalog():
    # Copy the seeded flight snapshot for non-search fields, overriding IDs and searchable dimensions.
    columns=[line.split("\t")[0] for line in sql("flight","SHOW COLUMNS FROM flight_instance").splitlines()]
    digits="("+" UNION ALL ".join(f"SELECT {i} AS d" for i in range(10))+")"
    numbers="SELECT "+"+".join(f"x{i}.d*{10**i}" for i in range(5))+" AS n FROM "+" CROSS JOIN ".join(f"{digits} x{i}" for i in range(5))
    start="DATE_ADD(DATE_ADD('2028-01-01',INTERVAL (FLOOR(n/10)%100) DAY), INTERVAL FLOOR(n/1000) MINUTE)"
    replacements={"id":"1000000+n","origin_code":"CONCAT('B',CHAR(65+n%10),'X')","destination_code":"'JFK'",
        "departure_date_time":start,"arrival_date_time":f"DATE_ADD({start},INTERVAL 5 HOUR)"}
    assert replacements.keys()<=set(columns)
    values=[replacements.get(c,"template."+c) for c in columns]
    sql("flight","INSERT INTO flight_instance ("+",".join(columns)+") SELECT "+",".join(values)+
        " FROM ("+numbers+") seq CROSS JOIN (SELECT * FROM flight_instance ORDER BY id LIMIT 1) template;")
    sql("flight","CREATE INDEX bench_route_date ON flight_instance(origin_code,destination_code,departure_date_time,id); ANALYZE TABLE flight_instance;")
    assert sql("flight","SELECT COUNT(*) FROM flight_instance WHERE id>=1000000")=="100000"

connections=threading.local()

def query(key):
    date=dt.date(2028,1,1)+dt.timedelta(days=key//10)
    origin="B"+chr(65+key%10)+"X"
    path=f"/api/flight-instances/search?origin={origin}&destination=JFK&date={date}&size=10&page=0"
    if not hasattr(connections,"gateway"):
        connections.gateway=http.client.HTTPConnection("127.0.0.1",15080,timeout=30)
    conn=connections.gateway
    try:
        conn.request("GET",path)
        response=conn.getresponse()
        body=response.read()
        if response.status!=200: return response.status,None
        page=json.loads(body)
        if len(page["content"])!=10 or page["totalElements"]!=100: raise ValueError("Wrong search page")
        return response.status,None
    except OSError:
        conn.close()
        raise

def stats():
    lines=redis("INFO","stats").splitlines()
    return {k:int(v) for k,v in (line.split(":",1) for line in lines if line.startswith("keyspace_"))}

def search():
    seed_catalog()
    workloads={"hot":[i%8 for i in range(500)],"spread":random.Random(941).sample(range(1000),500)}
    prev=None
    with tempfile.TemporaryDirectory() as tmp:
        overlay=Path(tmp)/"cache.yaml"
        for rnd in range(1,4):
            for enabled in ((False,True) if rnd%2 else (True,False)):
                if enabled!=prev:
                    # Keep the gateway path and filters, but remove discovery churn from the cache A/B.
                    config=Path(tmp)/"search-gateway.yaml"
                    original=(ROOT/"cloud/gateway/src/main/resources/application.yaml").read_text()
                    assert original.count("lb://flight-ops-service")==1
                    config.write_text(original.replace("lb://flight-ops-service","http://flight:5005"))
                    override={"services":{"flight":{"environment":{"FLIGHT_SEARCH_CACHE_ENABLED":str(enabled).lower()}},
                        "gateway":{"environment":{"SPRING_CONFIG_ADDITIONAL_LOCATION":"file:/bench/gateway.yaml"},
                                   "volumes":[{"type":"bind","source":str(config.resolve()),"target":"/bench/gateway.yaml","read_only":True}]}}}
                    overlay.write_text(json.dumps(override))
                    args=[arg for n in range(1,7) for arg in ("-f",f"compose.phase{n}.yaml")]
                    docker("compose","-p",PROJECT,*args,"-f",str(overlay),"up","-d","--no-deps","--force-recreate","flight","gateway")
                    wait_http(BASE+"/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-15")
                    # Let service discovery converge after replacing the flight JVM.
                    for attempt in range(40):
                        sample,_=batch(range(16),8,query)
                        if all(r[0]==200 for r in sample): break
                        time.sleep(2)
                    else: raise RuntimeError(f"Gateway not ready: {sample}")
                    prev=enabled
                for name,items in workloads.items():
                    # New namespace, same TTL and eviction policy. Warm JVM/DB with the same route stream.
                    redis("SET","search:v1:generation",uuid.uuid4().hex)
                    warm=([i%8 for i in range(200)] if name=="hot" else [i for i in range(200)])
                    warmrows,_=batch(warm,16,query)
                    if any(r[0]!=200 for r in warmrows): raise RuntimeError(f"Warmup failed: {collections.Counter(str(r[0]) for r in warmrows)}")
                    time.sleep(1.2)  # Allow Redis INFO counters to settle after warm-up.
                    before=stats()
                    rows,elapsed=batch(items,16,query)
                    expected=2*len(items) if enabled else 0
                    for _ in range(15):
                        after=stats()
                        hits=after["keyspace_hits"]-before["keyspace_hits"]
                        misses=after["keyspace_misses"]-before["keyspace_misses"]
                        if hits+misses>=expected: break
                        time.sleep(.2)
                    if hits+misses!=expected:
                        outcomes=collections.Counter(str(r[0]) for r in rows)
                        raise RuntimeError(f"Redis GET delta {hits}/{misses}; HTTP {outcomes}; first error {next((r for r in rows if r[0]!=200),None)}")
                    lat=[r[1] for r in rows if r[0]==200]
                    if len(lat)!=len(items): raise RuntimeError(f"HTTP outcomes: {collections.Counter(str(r[0]) for r in rows)}")
                    result=dict(round=rnd,cache=enabled,workload=name,requests=len(items),workers=16,
                        errors=len(items)-len(lat),seconds=round(elapsed,3),rps=round(len(rows)/elapsed,2),
                        p50_ms=quantile(lat,.50),p95_ms=quantile(lat,.95),page_hits=len(items)-misses if enabled else None)
                    REPORT["search"].append(result);save();print("search",result,flush=True)
def main():
    if not PROJECT.startswith("airline-bench-") or docker("inspect","--format",'{{index .Config.Labels "com.docker.compose.project"}}',container_name("db"))!=PROJECT:
        raise RuntimeError("Launch using run.py in a disposable benchmark project")
    REPORT["system"]=dict(python=platform.python_version(),os=platform.platform(),docker=docker("info","--format","{{.ServerVersion}}; CPUs={{.NCPU}}; RAM={{.MemTotal}}"),
                          utc=dt.datetime.now(dt.timezone.utc).isoformat())
    booking()
    search()
if __name__=="__main__": main()

