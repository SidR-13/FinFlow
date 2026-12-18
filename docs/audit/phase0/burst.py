import os; exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)),"probe.py")).read().split('h("P1')[0])
tot=collections.Counter()
for i in range(20):
    m,a=merchant(); k=f"b{i}"
    with ThreadPoolExecutor(100) as ex: rs=list(ex.map(lambda _:pay(a,1000,k),range(100)))
    c=collections.Counter(s for s,_ in rs); tot+=c
    after=pay(a,1000,k)[0]
    rows=sql(f"select count(*) from payments where merchant_id='{m}'")
    print(f"trial {i:2d} {dict(sorted(c.items()))} payment_rows={rows} retry_afterwards={after}")
print("total",dict(sorted(tot.items())))
