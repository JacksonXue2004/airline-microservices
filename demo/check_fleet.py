"""Fleet registration through the local authenticated gateway."""
import json
import time
from uuid import uuid4
from urllib.request import Request, urlopen
from check_access import BASE, principal, call

def main():
    owner, other, passenger = principal(1), principal(2), principal()
    for attempt in range(60):
        try:
            call("GET","/api/fleet",200,token=owner)
            break
        except RuntimeError as error:
            if "received 503" not in str(error) or attempt==59: raise
            time.sleep(1)
    data = dict(code="QA-"+uuid4().hex[:12],model="E190",manufacturer="Demo",
                seatingCapacity=90,economySeats=82,businessSeats=8,firstClassSeats=0,
                status="ACTIVE",isAvailable=True)
    call("GET","/api/fleet",401)
    call("GET","/api/fleet",403,token=passenger)
    call("POST","/api/fleet",403,data,passenger)
    for invalid in [dict(economySeats=83),dict(firstClassSeats=-1),dict(seatingCapacity=None),
                    dict(economySeats=0,businessSeats=0)]:
        call("POST","/api/fleet",400,{**data,**invalid},owner)
    req=Request(BASE+"/api/fleet",data=json.dumps(data).encode(),method="POST",headers={
        "Authorization":"Bearer "+owner,"Content-Type":"application/json","X-Airline-Id":"2"})
    with urlopen(req,timeout=12) as res:
        assert res.status==201
        plane=json.load(res)
    assert plane["airlineId"]==1 and plane["totalSeats"]==90
    assert any(p["id"]==plane["id"] for p in call("GET","/api/fleet",200,token=owner))
    assert all(p["airlineId"]==2 for p in call("GET","/api/fleet",200,token=other))
    call("POST","/api/fleet",409,data,owner)
    print("PASS: owner registration and listing, tenant isolation, cabin capacity, duplicate code and role checks.")

if __name__=="__main__":
    main()

