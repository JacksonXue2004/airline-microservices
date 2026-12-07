"""End-to-end simulated gateway checks. Uses isolated demo containers and disposable bookings."""
from local_stack import container_name
import subprocess
import time
import uuid
from urllib.error import HTTPError, URLError
from check_access import call, principal, SEARCH
from check_reservations import reserve

def wait_trip(token, ident, state):
    for _ in range(90):
        if call("GET","/api/bookings/"+ident,200,token=token)["state"]==state:
            return
        time.sleep(1)
    raise RuntimeError("Saga did not reach "+state)

def sql(service, statement):
    assert service in ("payment","inventory")
    container=container_name("payment-db" if service=="payment" else "reservations-db")
    return subprocess.check_output(["docker","exec","-i","-e","MYSQL_PWD=local_"+service,container,
            "mysql","-N","-udemo_"+service,"demo_"+service],input=statement.encode()).decode().strip()

def wait_payment_service(token):
    for _ in range(90):
        try:
            mode=call("GET","/api/payments/mode",200,token=token)
        except (RuntimeError,URLError,ConnectionError,TimeoutError):
            time.sleep(1)
            continue
        if mode["mode"]!="simulated":
            raise RuntimeError("This check requires simulated payment mode")
        return
    raise RuntimeError("Payment service unavailable through gateway")

def main():
    for _ in range(90):
        try:
            flights=call("GET",SEARCH,200)["content"]
            if flights: break
        except (RuntimeError,URLError,ConnectionError):
            pass
        time.sleep(1)
    else: raise RuntimeError("Seeded search unavailable")
    token,other=principal(),principal()
    wait_payment_service(token)
    def book():
        key=str(uuid.uuid4())
        for _ in range(60):
            status,trip=reserve(token,flights[0]["id"],key)
            if status!=503: break
            time.sleep(1)
        assert status==200, status
        return str(uuid.UUID(trip["id"]))
    def pay(ident,outcome):
        return call("POST",f"/api/payments/{ident}?outcome={outcome}",200,token=token)

    good=book()
    call("POST",f"/api/payments/{good}?outcome=SUCCESS",404,token=other)
    assert pay(good,"SUCCESS")["status"]=="PAID"
    wait_trip(token,good,"CONFIRMED")
    assert pay(good,"SUCCESS")["status"]=="PAID"
    # Redeliver the committed event as after a publisher crash before marking it sent.
    sql("payment",f"UPDATE payment_outbox SET sent=false WHERE booking_id='{good}'")
    for _ in range(30):
        if sql("payment",f"SELECT sent FROM payment_outbox WHERE booking_id='{good}'")=="1": break
        time.sleep(1)
    else: raise RuntimeError("Duplicate result was never republished")
    assert sql("inventory",f"SELECT COUNT(*) FROM sold_seat WHERE booking_id='{good}'")=="1"
    failed=book()
    pay(failed,"FAILURE")
    wait_trip(token,failed,"PAYMENT_FAILED")
    assert sql("inventory",f"SELECT accepted FROM seat_hold WHERE booking_id='{failed}'")=="0"
    late=book()
    kafka=container_name("kafka")
    try:
        subprocess.run(["docker","stop",kafka],check=True,stdout=subprocess.DEVNULL)
        pay(late,"SUCCESS")
        assert sql("payment",f"SELECT sent FROM payment_outbox WHERE booking_id='{late}'")=="0"
        # Advance only this synthetic hold's inventory deadline while its event is pending.
        sql("inventory",f"UPDATE seat_hold SET expires_at=CURRENT_TIMESTAMP-INTERVAL 1 SECOND WHERE booking_id='{late}'")
    finally:
        subprocess.run(["docker","start",kafka],check=True,stdout=subprocess.DEVNULL)
    wait_trip(token,late,"REFUNDED")
    assert pay(late,"SUCCESS")["status"]=="REFUNDED"
    assert sql("inventory",f"SELECT COUNT(*) FROM sold_seat WHERE booking_id='{late}'")=="0"
    payment=container_name("payment")
    try:
        subprocess.run(["docker","stop",payment],check=True,stdout=subprocess.DEVNULL)
        assert call("GET",SEARCH,200)["content"]
        held=book()
        wait_trip(token,held,"HELD")
        wait_trip(token,good,"CONFIRMED")
    finally:
        subprocess.run(["docker","start",payment],check=True,stdout=subprocess.DEVNULL)
    wait_payment_service(token)
    print("PASS: confirmed, duplicate, foreign payment denied, failure releases seat, Kafka outage/refund, search/hold/trips during payment outage.")
if __name__=="__main__":
    main()
