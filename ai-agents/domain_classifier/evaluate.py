import json
from classifier import classify

cases = json.load(open("test_cases.json", encoding="utf-8"))
correct = 0
for c in cases:
    got = classify(c["text"])["decision"]
    ok = got == c["expected"]
    correct += ok
    print(f"{'PASS' if ok else 'FAIL'}  expected={c['expected']:<12} got={got:<12} {c['text'][:60]}")
print(f"\nAccuracy: {correct}/{len(cases)} = {correct/len(cases):.0%}")