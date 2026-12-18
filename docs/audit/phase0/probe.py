import json, uuid, time, subprocess, collections, urllib.request, urllib.error
from concurrent.futures import ThreadPoolExecutor
B="http://localhost:8081"
def call(m,p,body=None,h=None,raw=None):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    r=urllib.request.Request(B+p,data=data,method=m,headers={"Content-Type":"application/json",**(h or {})})
    try:
        with urllib.request.urlopen(r,timeout=30) as x: s,t=x.status,x.read().decode()
    except urllib.error.HTTPError as e: s,t=e.code,e.read().decode()
    try: t=json.loads(t)
    except Exception: pass
    return s,t
def sql(q): return subprocess.check_output(["docker","exec","finflow-audit-postgres","psql","-U","finflow","-d","finflow","-tAc",q]).decode().strip()
def merchant():
    s,t=call("POST","/api/auth/register",{"name":"Probe","email":f"p{uuid.uuid4().hex[:8]}@x.dev","password":"password123"})
    return t["merchantId"],{"Authorization":"Bearer "+t["token"]}
def pay(a,amount=1000,key=None):
    return call("POST","/api/v1/payments",{"amount":amount,"currency":"USD"},{**a,"Idempotency-Key":key or str(uuid.uuid4())})
def brief(t): return {k:t[k] for k in ("status","amount","fraudScore","fraudFlags","error","message") if isinstance(t,dict) and k in t}
def h(x): print("\n== "+x)

h("P1 seeded demo login and seeded API key")
s,t=call("POST","/api/auth/login",{"email":"demo@finflow.dev","password":"password123"}); print("login",s)
print("seeded key pk_live_demo_testkey_0001 ->",call("GET","/api/v1/payments",h={"X-API-Key":"pk_live_demo_testkey_0001"}))
print("stored prefix:",sql("select prefix, length(prefix) from api_keys where prefix like 'pk_live_demo%'"))

h("P2 auth and input errors")
m,a=merchant()
print("no auth ->",call("GET","/api/v1/payments")[0])
print("bad bearer ->",call("GET","/api/v1/payments",h={"Authorization":"Bearer junk"})[0])
print("missing Idempotency-Key ->",call("POST","/api/v1/payments",{"amount":1,"currency":"USD"},a))
print("malformed JSON ->",call("POST","/api/v1/payments",h={**a,"Idempotency-Key":"k"},raw=b"{bad"))

h("P3 replay: same key, then same key with a different amount")
s1,t1=pay(a,1000,"same"); s2,t2=pay(a,1000,"same"); s3,t3=pay(a,999999,"same")
for s,t in ((s1,t1),(s2,t2),(s3,t3)): print(s,t["id"],brief(t))

h("P4 100 concurrent requests, one key")
m,a=merchant()
with ThreadPoolExecutor(100) as ex: rs=list(ex.map(lambda _:pay(a,1000,"burst"),range(100)))
print("status counts:",dict(collections.Counter(s for s,_ in rs)))
print("payment rows:",sql(f"select count(*) from payments where merchant_id='{m}'"),
      "ledger rows:",sql(f"select count(*) from ledger_entries l join payments p on p.id=l.payment_id where p.merchant_id='{m}'"))

h("P5 amount-only fraud: $1,000,000 single payment")
m,a=merchant(); s,t=pay(a,100_000_000); print(s,brief(t))

h("P6 velocity then very high amount (sequential)")
m,a=merchant()
for _ in range(5): pay(a)
s,t=pay(a,6_000_000); print(s,brief(t))
print("ledger rows for it:",sql(f"select count(*) from ledger_entries where payment_id='{t['id']}'"))
print("webhook rows for it:",sql(f"select event_type,status from webhook_events where payment_id='{t['id']}'"))
print("redis velocity keys:",subprocess.check_output(["docker","exec","finflow-audit-redis","redis-cli","--scan","--pattern","*veloc*"]).decode().strip() or "none")

h("P7 velocity under concurrency: 30 simultaneous $60,000 payments, distinct keys")
m,a=merchant()
with ThreadPoolExecutor(30) as ex: rs=list(ex.map(lambda _:pay(a,6_000_000),range(30)))
print("outcomes:",dict(collections.Counter((s,t.get("status")) for s,t in rs)))

h("P8 balance after a full refund")
m,a=merchant(); s,t=pay(a,5000)
print("balance before",call("GET","/api/v1/ledger/balance",h=a)[1])
print("refund",call("POST",f"/api/v1/payments/{t['id']}/refund",{"amount":5000},a)[0])
print("balance after",call("GET","/api/v1/ledger/balance",h=a)[1])

h("P9 20 concurrent full refunds of one 5000-cent payment")
for trial in range(3):
    m,a=merchant(); s,t=pay(a,5000); pid=t["id"]
    with ThreadPoolExecutor(20) as ex: rs=list(ex.map(lambda _:call("POST",f"/api/v1/payments/{pid}/refund",{"amount":5000},a),range(20)))
    print("trial",trial,"statuses",dict(collections.Counter(s for s,_ in rs)),"refunded cents",sql(f"select coalesce(sum(amount),0) from refunds where payment_id='{pid}'"))

h("P10 ledger balance check across all payments")
print("payments with debits<>credits:",sql("select count(*) from (select payment_id from ledger_entries group by 1 having sum(case when entry_type='DEBIT' then amount else -amount end)<>0) x"))

h("P11 Redis stopped")
m,a=merchant(); pay(a,1000,"before-outage")
subprocess.check_call(["docker","stop","finflow-audit-redis"],stdout=subprocess.DEVNULL)
try:
    for k in ("new-key","before-outage"):
        t0=time.time(); s,t=pay(a,1000,k); print(k,"->",s,brief(t),f"{time.time()-t0:.1f}s")
finally:
    subprocess.check_call(["docker","start","finflow-audit-redis"],stdout=subprocess.DEVNULL)
