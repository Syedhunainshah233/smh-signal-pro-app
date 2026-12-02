"""Reference GARCH(1,1) fits from the Python `arch` package (pip install arch).
Writes app/src/test/resources/garch_ref.json; QuantTest checks the Kotlin fit against it."""
import json
import numpy as np
from arch import arch_model

rng = np.random.default_rng(7)
out = []
for (w, a, b) in [(2e-6, 0.08, 0.90), (5e-6, 0.15, 0.80), (1e-6, 0.04, 0.95)]:
    n = 3000; r = np.zeros(n); v = w / (1 - a - b)
    for t in range(n):
        r[t] = np.sqrt(v) * rng.standard_normal(); v = w + a * r[t] ** 2 + b * v
    res = arch_model(r * 100, mean='Zero', vol='GARCH', p=1, q=1, rescale=False).fit(disp='off')
    out.append({"r": [float(x) for x in r], "true": [w, a, b],
                "arch": [float(res.params['omega']) / 1e4, float(res.params['alpha[1]']), float(res.params['beta[1]'])]})
json.dump(out, open('app/src/test/resources/garch_ref.json', 'w'))
