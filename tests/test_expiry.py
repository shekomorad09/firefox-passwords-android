import datetime
def normalize(exp, now=1797753600): # 2026-12-20
    if exp > 500_000_000_000_000: exp//=1_000_000
    elif exp > 500_000_000_000: exp//=1_000
    return min(exp, now+400*86400)
cases={1797753600:2026,1797753600000:2026,1797753600000000:2026,9999999999:2028,253402300799:2028}
for raw,year in cases.items():
    got=datetime.datetime.utcfromtimestamp(normalize(raw)).year
    assert got==year,(raw,got,year)
print("expiry tests PASS",cases)
