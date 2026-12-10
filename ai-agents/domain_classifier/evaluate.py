import json, time
from classifier import classify

cases = json.load(open("test_cases.json", encoding="utf-8"))
correct = 0
for c in cases:
    res = classify(c["text"])
    got = res["decision"]
    ok = got == c["expected"]
    correct += ok
    print(f"{'PASS' if ok else 'FAIL'}  {res['method']:<6} expected={c['expected']:<18} got={got:<18} {c['text'][:45]}")
    if not ok:
        print(f"      reason: {res['reason']}")
    time.sleep(10)   # keeps you under 15 requests per minute
print(f"\nAccuracy: {correct}/{len(cases)} = {correct/len(cases):.0%}")