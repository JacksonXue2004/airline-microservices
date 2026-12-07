"""Search cache acceptance against the local Compose demo."""
from local_stack import container_name
import json
import subprocess
import time
from urllib.parse import urlencode
from urllib.request import urlopen
from check_access import BASE, call, principal

CACHE = container_name("search-cache")

def redis(*args):
    return subprocess.check_output(["docker", "exec", CACHE, "redis-cli", "--raw", *args], text=True).strip()

def search(row, size=1, origin=None, page=0):
    query = urlencode(dict(origin=origin or row["departureAirport"]["iataCode"],
                           destination=row["arrivalAirport"]["iataCode"],
                           date=row["departureDateTime"][:10], size=size, page=page))
    with urlopen(BASE+"/api/flight-instances/search?"+query, timeout=10) as response:
        return json.load(response)

def hits():
    return int(next(line.split(":")[1] for line in redis("INFO","stats").splitlines()
                    if line.startswith("keyspace_hits:")))

def main():
    owner = principal(1)
    flight = call("GET","/api/flights/airline",200,token=owner)["content"][0]["id"]
    body = dict(flightId=flight, fareUsd=179, departureDateTime="2027-10-14T09:00:00",
                arrivalDateTime="2027-10-14T17:00:00")
    def schedule():
        return call("POST","/api/flight-instances",201,body,owner)
    first = schedule()
    page = search(first)
    initial = page["totalElements"]
    assert search(first,page=initial-1)["content"][0]["id"] == first["id"]
    before = hits()
    assert search(first,origin=" "+first["departureAirport"]["iataCode"].lower()+" ") == page
    assert hits() >= before + 2, "Repeated query did not read the cached page"
    assert search(first,size=2)["size"] == 2
    second = schedule()
    assert search(first)["totalElements"] == initial + 1
    assert search(first,page=initial)["content"][0]["id"] == second["id"]
    subprocess.run(["docker","stop",CACHE],check=True,stdout=subprocess.DEVNULL)
    try:
        third = schedule()
        assert search(first)["totalElements"] == initial + 2
        assert search(first,page=initial+1)["content"][0]["id"] == third["id"]
    finally:
        subprocess.run(["docker","start",CACHE],check=True,stdout=subprocess.DEVNULL)
    for _ in range(30):
        result = search(first)
        if result["totalElements"] == initial + 2 and redis("--scan","--pattern","search:v1:page:*"):
            break
        time.sleep(1)
    else:
        raise RuntimeError("Cache did not resume")
    print("PASS: normalized cache hit, page size, invalidation, writes and public search during Redis outage, recovery.")

if __name__ == "__main__":
    main()

