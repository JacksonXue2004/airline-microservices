"""Closed-loop HTTP benchmarks and failure drills. All destructive fixture writes require a generated benchmark project."""
import base64
import collections
import concurrent.futures
import datetime as dt
import hashlib
import hmac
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
from check_payments import wait_payment_service
from check_reservations import reserve

PROJECT=os.environ.get("AIRLINE_CHECK_PROJECT","")
REPORT={"booking":[],"search":[]}
RESULTS=os.environ.get("AIRLINE_BENCH_RESULTS","results.json")
def docker(*args,stdin=None):
    return subprocess.check_output(["docker",*args],input=stdin,text=True,cwd=ROOT).strip()

def sql(domain,statement):
    host={"flight":"db","user":"db","payment":"payment-db"}.get(domain,"reservations-db")
    return docker("exec","-i","-e","MYSQL_PWD=local_"+domain,container_name(host),"mysql","-N",
                  "-udemo_"+domain,"demo_"+domain,stdin=statement)

def redis(*args):
    return docker("exec",container_name("search-cache"),"redis-cli","--raw",*args)

def save():
    (HERE/RESULTS).write_text(json.dumps(REPORT,indent=2)+"\n",encoding="utf-8")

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
# ---- Drills behind the resume bullets: fault isolation, the payment saga under a broker outage, gateway security.
INBOX="http://127.0.0.1:18025/api/v1"
SEARCH_PATH="/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-15"

def quoted(ids): return ",".join(f"'{i}'" for i in ids)

def counts(domain,statement):
    rows=[line.split("\t") for line in sql(domain,statement).splitlines() if line]
    return {key:int(value) for key,value in rows}

def wait_until(what,check,timeout=240,interval=.5):
    start=time.perf_counter()
    while True:
        try:
            if check(): return round(time.perf_counter()-start,2)
        except (OSError,ValueError,KeyError,TypeError,RuntimeError,subprocess.CalledProcessError):
            pass
        if time.perf_counter()-start>timeout: raise RuntimeError("Timed out waiting for "+what)
        time.sleep(interval)

def stop(*services): docker("stop",*map(container_name,services))
def start(*services): docker("start",*map(container_name,services))

def request(method,path,token=None,body=None):
    headers={"Content-Type":"application/json"}
    if token: headers["Authorization"]="Bearer "+token
    req=Request(BASE+path,None if body is None else json.dumps(body).encode(),headers,method=method)
    with urlopen(req,timeout=30) as res:
        data=res.read()
        return res.status,json.loads(data) if data else None

def outcomes(rows): return dict(collections.Counter(str(r[0]) for r in rows))

def departure(owner,capacity,day):
    flight=call("GET","/api/flights/airline",200,token=owner)["content"][0]["id"]
    ident=call("POST","/api/flight-instances",201,dict(flightId=flight,fareUsd=210,
        departureDateTime=f"{day}T09:00:00",arrivalDateTime=f"{day}T15:00:00"),owner)["id"]
    sql("inventory",f"INSERT INTO stock(flight_id,capacity) VALUES ({int(ident)},{capacity})")
    return ident

def hold(token,flight):
    status,trip=reserve(token,flight,str(uuid.uuid4()))
    return status,(trip["id"] if status==200 and trip and trip["state"]=="HELD" else None)

def pay(token,ident,outcome="SUCCESS"):
    return request("POST",f"/api/payments/{ident}?outcome={outcome}",token)

def b64(data): return base64.urlsafe_b64encode(data).rstrip(b"=").decode()

def claims(token):
    part=token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(part+"="*(-len(part)%4)))

def mint(payload,key,alg="HS512"):
    # user-service signs with HS512 (its key is longer than 64 bytes), so the forgeries use the same algorithm.
    signing=b64(json.dumps({"alg":alg,"typ":"JWT"}).encode())+"."+b64(json.dumps(payload).encode())
    if alg=="none": return signing+"."
    return signing+"."+b64(hmac.new(key.encode(),signing.encode(),hashlib.sha512).digest())

def saga_lag():
    out=docker("exec",container_name("kafka"),"/opt/kafka/bin/kafka-consumer-groups.sh","--bootstrap-server",
               "localhost:9092","--describe","--group","booking-saga-v1")
    lags=[int(c[5]) for c in (line.split() for line in out.splitlines()) if len(c)>5 and c[0]=="booking-saga-v1" and c[5].isdigit()]
    return sum(lags) if lags else None

def ticket_emails(ids):
    for attempt in range(3):
        try:
            with urlopen(INBOX+"/messages?limit=5000",timeout=30) as res:
                messages=json.load(res)["messages"]
            break
        except TimeoutError:
            if attempt==2: raise
    wanted={"Your e-ticket ET-"+i:i for i in ids}
    return collections.Counter(wanted[m["Subject"]] for m in messages if m["Subject"] in wanted)

def check(name,result,expected):
    REPORT[name]=result; save(); print(name,json.dumps(result),flush=True)
    wrong={k:(result.get(k),v) for k,v in expected.items() if result.get(k)!=v}
    if wrong: raise RuntimeError(f"Unexpected {name} outcomes (actual, expected): {wrong}")

def isolation(n=200):
    """Stop payment, Kafka and the mail worker; search, sign-up, seat holds and trip history must keep working."""
    owner=principal(1)
    passengers=[principal() for _ in range(20)]
    wait_payment_service(passengers[0])
    flight=departure(owner,2*n+20,"2027-12-21")
    status,ticketed=hold(passengers[0],flight)
    if not ticketed: raise RuntimeError(f"Setup hold failed: {status}")
    stop("payment","kafka","notification")
    try:
        searches,_=batch(range(n),20,lambda i:request("GET",SEARCH_PATH))
        def signup(i):
            try: return 200,principal()
            except RuntimeError as error: return "failed",str(error)
        signups,_=batch(range(n//4),10,signup)
        holds,_=batch(range(n),20,lambda i:hold(passengers[i%20],flight))
        trips,_=batch(range(n),20,lambda i:request("GET","/api/bookings",passengers[i%20]))
        payments,_=batch(range(20),10,lambda i:pay(passengers[0],ticketed))
    finally:
        start("kafka","notification","payment")
    recovery=wait_until("payments to be accepted again",lambda:pay(passengers[0],ticketed)[0]==200,timeout=300)
    confirmed=wait_until("the booking paid after recovery to confirm",
        lambda:request("GET","/api/bookings/"+ticketed,passengers[0])[1]["state"]=="CONFIRMED",timeout=300)
    result=dict(per_route=n,stopped=["payment","kafka","notification"],search=outcomes(searches),
        signup_and_login=outcomes(signups),seat_holds=outcomes(holds),held=sum(1 for r in holds if r[2]),
        trip_history=outcomes(trips),payments_while_down=outcomes(payments),
        payments_while_down_p95_ms=quantile([r[1] for r in payments],.95),
        payments_while_down_max_ms=round(max(r[1] for r in payments),1),
        payment_recovery_s=recovery,confirmed_after_recovery_s=confirmed)
    check("isolation",result,dict(search={"200":n},signup_and_login={"200":n//4},seat_holds={"200":n},held=n,
        trip_history={"200":n}))

def saga(n=100,late=40):
    """Pay n holds while Kafka is down and let `late` of them lapse; the outbox must deliver every result once."""
    owner=principal(1)
    passengers=[principal() for _ in range(20)]
    wait_payment_service(passengers[0])
    flight=departure(owner,n,"2027-12-20")
    holds,_=batch(range(n),20,lambda i:hold(passengers[i%20],flight))
    held=[(passengers[i%20],r[2]) for i,r in enumerate(holds) if r[2]]
    if len(held)!=n: raise RuntimeError(f"Only {len(held)} of {n} holds: {outcomes(holds)}")
    ids=[ident for _,ident in held]
    stop("kafka")
    try:
        paid,_=batch(held,20,lambda p:pay(*p))
        buffered=int(sql("payment",f"SELECT COUNT(*) FROM payment_outbox WHERE NOT sent AND booking_id IN ({quoted(ids)})"))
        # While the broker is down nothing can confirm these payments; let `late` holds lapse in the meantime.
        sql("inventory",f"UPDATE seat_hold SET expires_at=CURRENT_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE booking_id IN ({quoted(ids[:late])})")
    finally:
        start("kafka")
    final=f"SELECT COUNT(*) FROM booking WHERE id IN ({quoted(ids)}) AND state IN ('CONFIRMED','REFUNDED')"
    recovery=wait_until("payment results to settle after the outage",lambda:int(sql("booking",final))==n,timeout=300)
    emailed=wait_until("tickets to be emailed",lambda:sum(ticket_emails(ids).values())>=n-late,timeout=240)
    def snapshot():
        mail=ticket_emails(ids)
        return dict(states=counts("booking",f"SELECT state,COUNT(*) FROM booking WHERE id IN ({quoted(ids)}) GROUP BY state"),
            sold=int(sql("inventory",f"SELECT COUNT(*) FROM sold_seat WHERE booking_id IN ({quoted(ids)})")),
            payments=counts("payment",f"SELECT status,COUNT(*) FROM payment WHERE booking_id IN ({quoted(ids)}) GROUP BY status"),
            outbox_sent=int(sql("payment",f"SELECT COUNT(*) FROM payment_outbox WHERE sent AND booking_id IN ({quoted(ids)})")),
            tickets_published=int(sql("booking",f"SELECT COUNT(*) FROM ticket_delivery WHERE published AND booking_id IN ({quoted(ids)})")),
            emails=sum(mail.values()),max_emails_per_booking=max(mail.values(),default=0))
    settled=snapshot()
    # Redeliver every result, as after an outbox crash between sending and marking rows sent.
    sql("payment",f"UPDATE payment_outbox SET sent=false WHERE booking_id IN ({quoted(ids)})")
    resent=f"SELECT COUNT(*) FROM payment_outbox WHERE sent AND booking_id IN ({quoted(ids)})"
    wait_until("the duplicates to be republished",lambda:int(sql("payment",resent))==n)
    wait_until("the saga to consume the duplicates",lambda:saga_lag()==0,timeout=120)
    time.sleep(10)  # Give a duplicate ticket or email time to surface before comparing.
    after=snapshot()
    expected=dict(states={"CONFIRMED":n-late,"REFUNDED":late},sold=n-late,payments={"PAID":n-late,"REFUNDED":late},
                  outbox_sent=n,tickets_published=n-late,emails=n-late,max_emails_per_booking=1)
    result=dict(bookings=n,lapsed_during_outage=late,payments_during_outage=outcomes(paid),buffered_in_outbox=buffered,
                settle_after_restart_s=recovery,emails_done_s=emailed,after_recovery=settled,after_redelivery=after,
                redelivery_changed_nothing=after==settled,matches_expected=settled==expected)
    check("saga",result,dict(payments_during_outage={"200":n},buffered_in_outbox=n,matches_expected=True,
                             redelivery_changed_nothing=True))

def gateway(n=100):
    """Forged, expired and revoked tokens must be refused, and a revocation-store outage must fail closed."""
    secret=os.environ["AIRLINE_PHASE2_SECRET"]
    real=claims(principal())
    now=int(time.time())
    def body(**changes):
        token={"iss":"airline-user-service","jti":str(uuid.uuid4()),"iat":now,"exp":now+3600,
               "userid":real["userid"],"email":real["email"],"authorities":"ROLE_USER",**changes}
        return {k:v for k,v in token.items() if v is not None}
    profile=lambda token:request("GET","/api/users/profile",token)
    def tampered():
        head,_,signature=mint(body(),secret).split(".")
        return head+"."+b64(json.dumps(body(authorities="ROLE_ADMIN")).encode())+"."+signature
    # The control is minted the same way as the forgeries, so each forgery differs only in what it tests.
    control,_=batch([mint(body(),secret) for _ in range(n)],20,profile)
    kinds={"wrong_key":lambda:mint(body(),"k"*64),"expired":lambda:mint(body(exp=now-60),secret),
           "wrong_issuer":lambda:mint(body(iss="someone-else"),secret),"no_jti":lambda:mint(body(jti=None),secret),
           "unsigned":lambda:mint(body(),None,"none"),"tampered":tampered}
    forged={name:outcomes(batch([make() for _ in range(n)],20,profile)[0]) for name,make in kinds.items()}
    sessions=[principal() for _ in range(n)]
    before,_=batch(sessions,20,profile)
    logout,_=batch(sessions,20,lambda token:request("POST","/auth/logout",token))
    after,_=batch(sessions,20,profile)
    live=[principal() for _ in range(20)]
    denied,_=batch(range(n),20,lambda i:request("POST","/api/flight-instances",live[i%20],{}))
    flight=call("GET",SEARCH_PATH,200)["content"][0]["id"]
    keys=[str(uuid.uuid4()) for _ in range(n)]
    stop("revocations")
    try:
        reads,_=batch(range(n),20,lambda i:request("GET","/api/bookings",live[i%20]))
        writes,_=batch(list(enumerate(keys)),20,lambda job:reserve(live[job[0]%20],flight,job[1]))
        public,_=batch(range(n),20,lambda i:request("GET",SEARCH_PATH))
    finally:
        start("revocations")
    created=int(sql("booking",f"SELECT COUNT(*) FROM booking WHERE request_key IN ({quoted(keys)})"))
    recovery=wait_until("sessions to be accepted again",lambda:profile(live[0])[0]==200,timeout=120)
    persisted,_=batch(sessions,20,profile)
    result=dict(requests_per_case=n,correctly_signed=outcomes(control),forged=forged,before_logout=outcomes(before),
                logout=outcomes(logout),after_logout=outcomes(after),passenger_on_owner_route=outcomes(denied),
                redis_down_reads=outcomes(reads),redis_down_writes=outcomes(writes),redis_down_bookings_created=created,
                redis_down_public_search=outcomes(public),redis_recovery_s=recovery,
                revoked_after_redis_restart=outcomes(persisted))
    check("gateway",result,dict(correctly_signed={"200":n},forged={k:{"401":n} for k in kinds},before_logout={"200":n},
        logout={"204":n},after_logout={"401":n},passenger_on_owner_route={"403":n},redis_down_reads={"503":n},
        redis_down_writes={"503":n},redis_down_bookings_created=0,redis_down_public_search={"200":n},
        revoked_after_redis_restart={"401":n}))

SCENARIOS=dict(booking=lambda:booking(),search=lambda:search(),isolation=isolation,saga=saga,gateway=gateway)

def main():
    if not PROJECT.startswith("airline-bench-") or docker("inspect","--format",'{{index .Config.Labels "com.docker.compose.project"}}',container_name("db"))!=PROJECT:
        raise RuntimeError("Launch using run.py in a disposable benchmark project")
    REPORT["system"]=dict(python=platform.python_version(),os=platform.platform(),docker=docker("info","--format","{{.ServerVersion}}; CPUs={{.NCPU}}; RAM={{.MemTotal}}"),
                          utc=dt.datetime.now(dt.timezone.utc).isoformat())
    chosen=[s.strip() for s in os.environ.get("AIRLINE_BENCH_SCENARIOS","booking,search").split(",") if s.strip()]
    REPORT["scenarios"]=chosen
    for name in chosen: SCENARIOS[name]()
if __name__=="__main__": main()

