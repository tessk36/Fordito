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

UJ = """Köszönöm, hogy eljöttetek, kezdjük. Az első téma az irodafelújítás. A festés eredetileg március 3-án kezdődött volna, de a festék késik, ezért március 10-én kezdünk. Kiss Júlia holnapig felhívja a festőt. A második a honlap. Az új honlap színeiről vitatkoztunk, de ma nem döntöttünk, a jövő héten visszatérünk rá. Varga Tamás péntekig feltölti a hiányzó képeket. Megállapodtunk, hogy a hirdetésre legfeljebb 150 ezer forintot költünk. Nagy Éva minden hétfőn elküldi a látogatottsági adatokat. Attól tartok, hogy a tárhely nem bírja majd a forgalmat. A következő megbeszélés március 12-én délelőtt tízkor lesz. Na, kapcsold ki a felvételt."""
END = """
Szabályok: csak a szövegben szereplő tényeket írd le, a neveket, dátumokat és összegeket pontosan. Rövid, hibátlan magyar mondatokat írj. A félrehallott szót az értelme szerint javítsd, a felvételről és a tesztelésről szóló beszélgetést hagyd ki. Ha egy részhez nincs adat, hagyd ki a részt. Ne írj bevezetőt."""
STRUCT = """Készíts emlékeztetőt a megbeszélés leiratából, ezzel a szerkezettel:
**Lényeg:** egy-két mondat, amely megnevezi az összes témát.
**Feladatok:** minden sor egy ember és a vállalása, határidővel. Mindenki szerepeljen, aki vállalt valamit.
**Döntések:** amiben megállapodtak, vagy ami megváltozott, az okával. A személyes feladatokat ide ne írd.
**Kockázatok:** ami gondot vagy késést okozhat.
**Nyitott kérdések:** amiről még nem döntöttek.
**Következő megbeszélés:** csak akkor, ha elhangzott az időpontja.
"""
EX = """
Példa. Ha a szöveg ez: „A kerti ünnepség esőnap miatt június 9-re került át. Pál Rita keddig megrendeli a sátrat. Bíró Ádám hetente locsol. A zenekarról még nem döntöttünk.”, akkor a válasz:
**Lényeg:** A kerti ünnepség új időpontjáról, az előkészületekről és a zenekarról volt szó.
**Feladatok:**
* Pál Rita: megrendeli a sátrat – keddig
* Bíró Ádám: locsol – hetente
**Döntések:**
* Az ünnepség az eső miatt június 9-re került át.
**Nyitott kérdések:**
* Melyik zenekar játsszon az ünnepségen?
A példa adatait ne használd fel.
"""
V = {"A": STRUCT + END, "B": STRUCT + EX + END}
t = time.time()
with litert_lm.Engine(model, backend=litert_lm.Backend.CPU(), max_num_tokens=4000, enable_ynnpack=False) as e:
    for v, ins in list(V.items())[1:]:
        for title, txt in (("JEG4", JEG4), ("UJ", UJ)):
            for run in range(1):
                t = time.time()
                with e.create_conversation(system_message=system, max_output_tokens=900,
                        sampler_config=litert_lm.SamplerConfig(top_k=40, top_p=0.95, temperature=0.3, seed=run+7)) as c:
                    r = c.send_message(ins + "\n\nSzöveg:\n" + txt)
                text = "".join(p.get("text", "") for p in r["content"])
                print(f"### {name} {v} {title} #{run+1} {time.time()-t:.1f} mp\n{text}\n", flush=True)
