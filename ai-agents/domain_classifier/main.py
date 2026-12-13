import json, sys
from classifier import classify

article = sys.argv[1] if len(sys.argv) > 1 else input("Paste article: ")
print(json.dumps(classify(article), indent=2))