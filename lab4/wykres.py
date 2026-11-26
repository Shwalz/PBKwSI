import csv
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

rows = list(csv.DictReader(open("results/zad1.csv")))
series = {}
for r in rows:
    series.setdefault(r["tryb"], []).append((int(r["trudnosc"]), float(r["srednia_ms"]), float(r["odch_std_ms"])))

fig, axes = plt.subplots(1, 2, figsize=(11, 4.2))
for ax, log in zip(axes, (False, True)):
    for name, pts in series.items():
        x = [p[0] for p in pts]
        y = [p[1] for p in pts]
        ax.plot(x, y, marker="o", label=name)
    ax.set_xlabel("poziom trudności")
    ax.set_ylabel("średni czas wydobycia [ms]")
    ax.set_xticks(range(1, 7))
    ax.grid(True, alpha=0.3)
    ax.legend()
    if log:
        ax.set_yscale("log")
        ax.set_title("Skala logarytmiczna")
    else:
        ax.set_title("Skala liniowa")
fig.tight_layout()
fig.savefig("wykres.png", dpi=130)
print("Zapisano wykres.png")
