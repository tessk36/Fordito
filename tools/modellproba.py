"""Az app valódi utasításaival futtat egy Gemma-fájlt a LiteRT-LM motoron (processzor)."""
import re, sys, time, textwrap
import litert_lm
model, name = sys.argv[1:3]
B = "app/src/main/java/hu/orajegyzet/ai/"
join = lambda s: "".join(re.findall(r'"((?:[^"\\]|\\.)*)"', s)).replace("\\n", "\n")
st = open(B + "SummaryStyles.kt", encoding="utf-8").read()
rules = join(re.search(r'const val RULES =(.*?)\n\n', st, re.S).group(1))
default = textwrap.dedent(re.search(r'val DEFAULT: String = """\n(.*?)\n\s*"""', st, re.S).group(1)) + rules
system = join(re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n', open(B + "GemmaEngine.kt", encoding="utf-8").read(), re.S).group(1))
probe = re.search(r'PROMPT = "(.*?)"', open(B + "GemmaCheck.kt", encoding="utf-8").read()).group(1)
JEG4 = """A heti megbeszélésen három dolgot beszéltünk meg. A raktári program indulása január 22-ére csúszik, mert a győri hálózat még nem készült el. Kovács Anna január 19-ig megírja a felhasználói útutatót. Tóth Gábor jövő hétre bekér három árajánlatot két vonalkódolvasóra, de a vásárlásról még nem töltöttünk. Szabó Péter minden nap délután négykor jelentést küld a hálózat állapotáról. Eddig tart. Oké, köszönöm szépen. Remélem, hogy ez elég lesz a teszteléshez, így ez a 41 másod fel."""
t = time.time()
with litert_lm.Engine(model, backend=litert_lm.Backend.CPU(), max_num_tokens=4000, enable_ynnpack=False) as e:
    print(f"### {name} betöltés {time.time()-t:.1f} mp")
    for title, prompt, n in (("PRÓBA", probe, 80), ("JEG-004", default + "\n\nSzöveg:\n" + JEG4, 1500)):
        for run in range(1 if n == 80 else 3):
            t = time.time()
            with e.create_conversation(system_message=system, max_output_tokens=n,
                    sampler_config=litert_lm.SamplerConfig(top_k=40, top_p=0.95, temperature=0.3, seed=run)) as c:
                r = c.send_message(prompt)
            text = "".join(p.get("text", "") for p in r["content"]) if isinstance(r, dict) else str(r)
            print(f"### {name} {title} #{run+1} {time.time()-t:.1f} mp\n{text}\n", flush=True)
