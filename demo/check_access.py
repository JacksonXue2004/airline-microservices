"""Phase-two HTTP acceptance. Provision synthetic principals only in the isolated Compose database."""
from local_stack import container_name
import json
import secrets
import subprocess
import time
import uuid
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

BASE = "http://127.0.0.1:15080"
SEARCH = "/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-15"
DB = container_name("db")
REDIS = container_name("revocations")

def call(method, path, expected, body=None, token=None):
    headers = {"Content-Type":"application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = Request(BASE + path, None if body is None else json.dumps(body).encode(), headers, method=method)
    try:
        with urlopen(req, timeout=12) as response:
            status, data = response.status, response.read()
    except HTTPError as error:
        status, data = error.code, error.read()
    if status != expected:
        raise RuntimeError(f"{method} {path}: expected {expected}, received {status}")
    return json.loads(data) if data and status < 300 else None

def principal(airline=None):
    suffix = uuid.uuid4().hex
    account = {"email":f"qa-{suffix}@example.invalid","password":secrets.token_urlsafe(24),"fullName":"Phase two QA"}
    call("POST","/auth/signup",200,account)
    if airline is not None:
        # Two demo assignments exercise the production login path without exposing a role-grant HTTP API.
        assert airline in (1,2)
        sql = f"UPDATE user SET role=2, airline_id={airline} WHERE email='qa-{suffix}@example.invalid';"
        subprocess.run(["docker","exec","-i","-e","MYSQL_PWD=local_user",DB,"mysql","-udemo_user","demo_user"],
                       input=sql.encode(), check=True)
    return call("POST","/auth/login",200,account)["jwt"]

def main():
    for _ in range(60):
        try:
            if call("GET",SEARCH,200)["content"]:
                break
        except (RuntimeError,URLError,ConnectionError):
            time.sleep(2)
    else:
        raise RuntimeError("Gateway discovery or phase-one data is not ready")
    call("GET","/api/users/profile",401)
    passenger = principal()
    assert call("GET","/api/users/profile",200,token=passenger)["role"] == "ROLE_USER"
    call("POST","/api/flight-instances",403,{},passenger)
    owner = principal(1)
    flights = call("GET","/api/flights/airline",200,token=owner)["content"]
    assert flights
    foreign = principal(2)
    payload = {"flightId":flights[0]["id"],"departureDateTime":"2027-06-11T19:30:00",
               "arrivalDateTime":"2027-06-12T04:30:00","fareUsd":222}
    call("POST","/api/flight-instances",403,payload,foreign)
    call("POST","/api/flight-instances",201,payload,owner)
    call("POST","/auth/logout",204,token=passenger)
    call("GET","/api/users/profile",401,token=passenger)
    try:
        subprocess.run(["docker","stop",REDIS],check=True,stdout=subprocess.DEVNULL)
        call("GET",SEARCH,200)
        call("GET","/api/users/profile",503,token=owner)
    finally:
        subprocess.run(["docker","start",REDIS],check=True,stdout=subprocess.DEVNULL)
    for _ in range(20):
        try:
            call("GET","/api/users/profile",200,token=owner)
            break
        except RuntimeError:
            time.sleep(1)
    call("GET","/api/users/profile",401,token=passenger)
    print("PASS: discovery search, anonymous 401, passenger 403, own publish 201, foreign publish 403, logout 401, Redis outage and recovery.")
if __name__ == "__main__":
    main()
