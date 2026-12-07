"""Run against the seeded local Compose stack in simulated payment mode."""
from local_stack import container_name
import json
import subprocess
import time
import uuid
from urllib.request import Request, urlopen
from urllib.error import URLError

from check_access import BASE, call, principal
from check_reservations import reserve
from check_payments import wait_trip

INBOX = "http://127.0.0.1:18025/api/v1"
SMTP = container_name("mailpit")
WORKER = container_name("notification")

def main():
    owner, passenger, other = principal(1), principal(), principal()
    assert call("GET","/api/payments/mode",200,token=passenger)["mode"] == "simulated"
    email = call("GET","/api/users/profile",200,token=passenger)["email"]
    flight = call("GET","/api/flights/airline",200,token=owner)["content"][0]["id"]
    departure = call("POST","/api/flight-instances",201,{"flightId":flight,"fareUsd":167,
        "departureDateTime":"2027-09-14T23:00:00","arrivalDateTime":"2027-09-15T07:00:00"},owner)
    status, trip = reserve(passenger,departure["id"],str(uuid.uuid4()))
    assert status == 200, status
    ident = trip["id"]
    path = "/api/bookings/"+ident+"/ticket"
    call("GET",path,409,token=passenger)
    subprocess.run(["docker","stop",SMTP],check=True,stdout=subprocess.DEVNULL)
    try:
        call("POST",f"/api/payments/{ident}?outcome=SUCCESS",200,token=passenger)
        wait_trip(passenger,ident,"CONFIRMED")
        call("GET",path,404,token=other)
        with urlopen(Request(BASE+path,headers={"Authorization":"Bearer "+passenger}),timeout=8) as response:
            ticket = response.read().decode()
            assert "attachment" in response.headers["Content-Disposition"]
            assert "ET-"+ident in ticket and trip["flightNumber"] in ticket and "USD 167" in ticket
        for _ in range(60):
            logs = subprocess.check_output(["docker","logs","--tail","200",WORKER],stderr=subprocess.STDOUT)
            if ("Ticket "+ident+" email deferred").encode() in logs: break
            time.sleep(1)
        else: raise RuntimeError("SMTP failure was not observed")
        subprocess.run(["docker","restart",WORKER],check=True,stdout=subprocess.DEVNULL)
    finally:
        subprocess.run(["docker","start",SMTP],check=True,stdout=subprocess.DEVNULL)
    for _ in range(75):
        try:
            with urlopen(INBOX+"/messages",timeout=5) as response:
                messages=json.load(response)["messages"]
        except (TimeoutError, ConnectionError, URLError):
            time.sleep(1)
            continue
        matching=[m for m in messages if m["Subject"]=="Your e-ticket ET-"+ident]
        if matching:
            assert len(matching)==1 and matching[0]["To"][0]["Address"]==email
            with urlopen(INBOX+"/message/"+matching[0]["ID"],timeout=5) as response:
                assert json.load(response)["Text"].strip().splitlines()==ticket.strip().splitlines()
            print("PASS: confirmed ticket downloadable during SMTP outage, ownership enforced, queued email survives worker restart and matches ticket.")
            return
        time.sleep(1)
    raise RuntimeError("Ticket email did not arrive")

if __name__=="__main__":
    main()
