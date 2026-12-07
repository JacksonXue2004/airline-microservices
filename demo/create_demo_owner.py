"""Create a NEW local demo owner for seeded airline 1. Never promotes an existing email."""
from getpass import getpass
import re
import subprocess
from check_access import call, DB

email = input("New local owner email: ").strip()
password = getpass("Choose a password (12+ characters): ")
if len(password) < 12 or not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", email):
    raise SystemExit("Enter a valid email and a password of at least 12 characters.")
created = call("POST","/auth/signup",200,{"email":email,"password":password,"fullName":"Demo operations"})
uid = int(created["user"]["id"])
sql = f"UPDATE user SET role=2, airline_id=1 WHERE id={uid} AND role=1;"
subprocess.run(["docker","exec","-i","-e","MYSQL_PWD=local_user",DB,"mysql","-udemo_user","demo_user"],
               input=sql.encode(),check=True)
session = call("POST","/auth/login",200,{"email":email,"password":password})
if session["user"]["role"] != "ROLE_AIRLINE_OWNER":
    raise SystemExit("Owner provisioning failed.")
call("POST","/auth/logout",204,token=session["jwt"])
call("POST","/auth/logout",204,token=created["jwt"])
print("Demo owner ready. Open /admin and sign in.")
