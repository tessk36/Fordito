"""Az app valódi utasításaival (és változataival) futtat egy Gemma-fájlt a LiteRT-LM motoron, és pontozza a tényeket."""
import re, sys, time
import litert_lm
model, name = sys.argv[1:3]
B = "app/src/main/java/hu/orajegyzet/ai/"
join = lambda s: "".join(re.findall(r'"((?:[^"\\]|\\.)*)"', s)).replace("\\n", "\n")
st = open(B + "SummaryStyles.kt", encoding="utf-8").read()
example = re.search(r'val EXAMPLE = """(.*?)"""', st, re.S).group(1)
P0 = re.search(r'const val DEFAULT = """(.*?)"""', st, re.S).group(1).replace("$EXAMPLE", example)
block = re.search(r'BLOCK_FACTS_PROMPT[^=]*=(.*?)\n(?:\n|\})', st, re.S).group(1)
block = block.split('"""')[1].strip() if '"""' in block else join(block)
system = join(re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n', open(B + "GemmaEngine.kt", encoding="utf-8").read(), re.S).group(1))
P1 = """Készíts emlékeztetőt a megbeszélés leiratából, ezzel a szerkezettel:
**Lényeg:** egy-két gördülékeny mondat: milyen témákról volt szó, és mi a legfontosabb eredmény.
**Feladatok:** minden sor egy ember és a vállalása, határidővel. Mindenki szerepeljen, aki vállalt valamit. Ha a felelős vagy a határidő közben megváltozott, csak a végleges szerepeljen.
**Döntések:** amiben megállapodtak, vagy ami megváltozott, az okával. A személyes feladatokat ide ne írd.
**Kockázatok:** ami ezután gondot vagy késést okozhat. A döntéseket itt ne ismételd meg.
**Nyitott kérdések:** amiről még nem döntöttek, teljes kérdő mondatban, a tárgyát megnevezve.
**Következő megbeszélés:** csak akkor, ha elhangzott az időpontja.

Példa. Ha a szöveg ez: „A kerti ünnepség esőnap miatt június 9-re került át. Pál Rita keddig megrendeli a sátrat. Bíró Ádám hetente locsol. Félek, hogy kevés lesz a szék. Zenekart is hívnánk, de erről még nem döntöttünk.”, akkor a válasz:
**Lényeg:** A kerti ünnepség az eső miatt június 9-re került át. Szó volt még az előkészületekről és a zenekarról.
**Feladatok:**
* Pál Rita: megrendeli a sátrat – keddig
* Bíró Ádám: locsol – hetente
**Döntések:**
* Az ünnepség az eső miatt június 9-én lesz.
**Kockázatok:**
* Kevés lehet a szék.
**Nyitott kérdések:**
* Hívjanak-e zenekart az ünnepségre?
A példa adatait ne használd fel.

Szabályok: csak a szövegben szereplő tényeket írd le, a neveket, dátumokat és összegeket pontosan. Rövid, egyszerű, természetes magyar mondatokat írj, igével: „a festék késik”, ne „a festék késése okán”. A félrehallott szót az értelme szerint javítsd, a felvételről és a tesztelésről szóló beszélgetést hagyd ki. Ha egy részhez nincs adat, hagyd ki a részt. Ne írj bevezetőt."""
P2 = P1.replace("egy ember és a vállalása, határidővel.", "egy ember és a vállalása, határidővel, harmadik személyben („megírja”, „beszél”)."
  ).replace("amiről még nem döntöttek, teljes kérdő mondatban, a tárgyát megnevezve.", "minden, amit nyitva hagytak vagy későbbre halasztottak. Magát az eldöntendő kérdést írd le, a tárgyát megnevezve („Legyen-e …?”, „Melyik …?”), ne azt, hogy megállapodtak-e.")
assert P2.count("Legyen-e") == 1 and "harmadik" in P2
T = {}
T["REJTETT"] = ("""Sziasztok, hallotok engem? Igen, hallunk. Jó, akkor kezdem. A lépcsőház felújításáról és a kerékpártárolóról lesz szó, meg a közös költségről. Először a lépcsőház. Két ajánlat jött, az egyik 2 millió 400 ezer, a másik 2 millió 100 ezer forint. Az olcsóbb cég csak májusban tudna kezdeni, a drágább már áprilisban. Hegedűs Márta szerint várjuk meg az olcsóbbat. Én is ezt mondom. Szavazzunk. Hatan igen, egy nem. Akkor az olcsóbb céget bízzuk meg, májusi kezdéssel. A szerződést Fodor Gergely készíti elő február 20-ig. Rendben, bár inkább legyen február 25, mert előtte utazom. Jó, akkor 25-e. Hegedűs Márta addig bekéri a cég referenciáit. A kerékpártároló. Többen szeretnék az udvarra, mások a pincébe. A pince nedves, ott rozsdásodhatnak a biciklik. Ebben ma nem tudunk dönteni, kérdezzük meg a lakókat. Oláh Nóra összeállít egy kérdőívet, és március 1-jén kiküldi mindenkinek. A közös költség április 1-től 8 százalékkal emelkedik, ezt megszavaztuk. Azt viszont még nem tudjuk, honnan lesz pénz a kapu javítására. A biztosító sem válaszolt még, és ha nem fizet, az egész nekünk marad. Simon Pál, te beszélsz velük? Igen, hétfőn felhívom a biztosítót. A következő lakógyűlés március 18-án este hatkor lesz. Köszönöm, sziasztok.""",
 [r"Fodor Gergely.*szerződés.*február 25", r"Hegedűs Márta.*referenci", r"Oláh Nóra.*kérdőív.*március 1", r"Simon Pál.*biztosító.*hétfő", r"(?s)Döntések.*(olcsóbb|100)", r"8 ?(százalék|%)", r"(?s)Nyitott.*(kerékpár|udvar|pince)", r"(?s)Nyitott.*kapu", r"(?s)Kockázat.*biztosító", r"március 18"], [r"február 20", r"Megállapodtak-e"])
T["JEG4"] = ("""A... mondhatod. Rendben, várom. Mehet, mondjad a halandzsát vagy a szöveget. A heti megbeszélésen három dolgot beszéltünk meg. A raktári program indulása január 22-ére csúszik, mert a győri hálózat még nem készült el. Kovács Anna január 19-ig megírja a felhasználói útutatót. Tóth Gábor jövő hétre bekér három árajánlatot két vonalkódolvasóra, de a vásárlásról még nem döntöttünk. Szabó Péter minden nap délután négykor jelentést küld a hálózat állapotáról. Eddig tart. Oké, köszönöm szépen, remélem, hogy ez elég lesz a teszteléshez, így ez a 41 másod fel.""",
 [r"Kovács Anna.*január 19", r"Tóth Gábor.*három árajánlat", r"Szabó Péter.*jelentés", r"január 22", r"győri", r"(?s)Nyitott.*(vonalkód|olvasó)"], [r"41", r"teszt"])
T["HOSSZU"] = ("""Jó napot mindenkinek, köszönöm, hogy eljöttetek, akkor kezdjük is. Jelen van Molnár Katalin, Farkas Bence, Szűcs Dóra, Balogh Zoltán és jómagam, Lengyel István. Négy témánk van mára: a győri üzlet nyitása, a webáruház, a karácsonyi készlet maradéka és a munkaidő-beosztás.
Kezdjük az üzlettel. A nyitást eredetileg február 2-ára terveztük. Farkas Bence, hogy állunk az engedéllyel? Hát, az engedély még nincs meg, a hivatal hiánypótlást kért, és szerintem két hét csúszás biztosan lesz. Jó, akkor állapodjunk meg abban, hogy a nyitás február 16-a, hétfő. Mindenkinek megfelel? Igen, rendben. Akkor ezt így elfogadtuk. Bence, a hiánypótlást mikorra adod be? Január 8-ig beadom. Rendben. A bútorokat ki rendeli meg? Azt eredetileg én vállaltam, de Dóra jobban ismeri a gyártót. Jó, akkor átveszem, mondta Dóra, január 12-ig megrendelem a polcokat és a pultot. Köszönöm, akkor a bútor Szűcs Dóráé. A keret erre 850 ezer forint, ennél többet nem költhetünk. Attól félek, hogy a gyártó januárban torlódik, tavaly is hat hetet vártunk a polcokra. Ez tényleg gond lehet, figyeljünk rá.
Menjünk tovább a webáruházra. Balogh Zoltán, mi a helyzet? Az új fizetési modul elkészült, de a bank még nem adta ki az éles kulcsot. Amíg ez nincs meg, addig csak utánvéttel lehet fizetni. Mikorra várható? Azt mondták, a jövő héten, de biztosat nem ígértek. Zoltán, kérlek, szerdán hívd fel őket, és írd meg nekem, mit mondtak. Rendben, szerdán felhívom a bankot. Felmerült az is, hogy legyen-e ingyenes szállítás. Katalin szerint 15 ezer forint felett kellene, szerintem ez drága nekünk. Hosszan beszéltünk róla, de nem jutottunk dűlőre, úgyhogy ezt nyitva hagyjuk. Katalin, tudnál erről egy számítást készíteni? Igen, a következő megbeszélésre hozok egy kimutatást arról, mennyibe kerülne.
A harmadik a karácsonyi készlet. Maradt 340 doboz díszünk. Azt javaslom, hogy tartsunk rá 40 százalékos kiárusítást január 5-től január 31-ig. Ezzel egyetértek. Én is. Jó, akkor ez a döntés, 40 százalék. A plakátot Dóra megcsinálja még ma. Igen, délutánra kész lesz. És ami január végén is megmarad, azt felajánljuk az óvodának? Ezt majd akkor meglátjuk, most ne döntsünk róla.
Végül a beosztás. Januártól szombaton is nyitva leszünk, kilenctől egyig. Ebben már korábban megegyeztünk, csak megerősítem. Bence minden hónap huszadikáig elküldi a következő havi beosztást. Igen, ezt vállalom. Egy gond van, hogy Katalin februárban két hétig szabadságon lesz, és ha közben valaki megbetegszik, nem lesz elég emberünk a nyitásra. Igaz, erre gondolni kell. Én pedig, mármint Lengyel István, pénteken beszélek a diákszövetkezettel, hogy tudnak-e két embert adni.
Van még valami? Nincs. Akkor a következő megbeszélés január 14-én, szerdán délelőtt tíz órakor lesz, ugyanitt. Köszönöm mindenkinek. Leállíthatod a felvételt.""",
 [r"február 16", r"Farkas Bence.*hiánypótlás.*január 8|Farkas Bence.*január 8", r"Szűcs Dóra.*(polc|bútor).*január 12|Szűcs Dóra.*január 12", r"850", r"Balogh Zoltán.*bank.*szerd|Balogh Zoltán.*szerd", r"Molnár Katalin.*(számítás|kimutatás)", r"40 ?(százalék|%)", r"Dóra.*plakát", r"Bence.*beosztás", r"Lengyel István.*(diák|szövetkezet)", r"(?s)Nyitott.*szállítás", r"(?s)Nyitott.*óvod", r"(?s)Kockázat.*(gyártó|torlód|polc)", r"(?s)Kockázat.*(szabadság|ember|beteg)", r"január 14", r"szombat"],
 [r"február 2[^0-9]", r"felvétel", r"István.*(polc|bútor)"])

T["JEG5"] = ("""Rendben, olvasom. Jó napot mindenkinek, kezdjük a heti megbeszélést. Jelen van Kelemen Judit, Barta László, Fekete Ádám és Vörös Eszter. Három témánk van: az új raktár, a céges autók és a tavaszi kiállítás. Kezdjük a raktárral! A költözést eredetileg február 9-ére terveztük, de a padló burkolása késik. Megállapodtunk, hogy február 23-án költözünk. Barta László megrendeli a teherautót január 20-áig. László közben jelezte, hogy a jövő héten szabadságon van, ezért ezt átveszi tőle Fekete Ádám, a határidő marad. Kelemen Judit január 15-ig elkészíti a leltárt. Attól tartunk, hogy a fűtés nem készül el időben, És akkor az érzékeny árut nem tudjuk átvinni. A második téma a céges autók. Két autónak márciusban lejár a műszaki vizsgája. Vörös Eszter február végéig időpontot foglal a szervizben. Felmerült, hogy vegyünk-e egy elektromos autót. Az ára 14 millió forint lenne. Erről ma nem döntöttünk, előbb megvárjuk a pályázat kiírását. A harmadik a tavaszi kiállítás. Úgy döntöttünk, hogy részt veszünk rajta, legfeljebb 600 ezer forintos kerettel. Barta László a szabadsága után január 18-áig leadja a jelentkezést. Kelemen Judit minden pénteken beszámol az előkészületekről. Azt még nem tudjuk, ki fog a standon dolgozni. A következő megbeszélés január 13-án, délután két órakor lesz. Köszönöm mindenkinek!""",
 [r"február 23", r"Fekete Ádám.*teherautó.*január 20", r"Kelemen Judit.*leltár.*január 15", r"Vörös Eszter.*időpont", r"Barta László.*jelentkezés.*január 18", r"Kelemen Judit.*pénteken", r"600 ezer", r"(?s)Nyitott.*(vegy|vásár|venn|vesz).*autó|(?s)Nyitott.*autó.*(vegy|vásár|venn|vesz)".replace("|(?s)", "|"), r"(?s)Nyitott.*stand", r"(?s)Kockázat.*fűtés.*(késh|lehet|esetleg|ha |nem biztos|talán)", r"január 13"], [r"nem tudják átvinni\.?$(?<!ha)", r"Barta László.*teherautó"])
import subprocess
def nonwords(text):
    names = set(re.findall(r"[^\W\d_]+", " ".join(t[0] for t in T.values())))
    clean = re.sub(r"\d+[^\s,.;]*", " ", text)
    r = subprocess.run(["hunspell", "-l", "-i", "utf-8", "-d", "app/src/main/assets/spell/hu_HU"], input=clean, capture_output=True, text=True)
    return sorted({w for w in r.stdout.split() if w not in names and len(w) > 2})
P3 = P2.replace("**Kockázatok:** ami ezután gondot vagy késést okozhat. A döntéseket itt ne ismételd meg.",
  "**Kockázatok:** ami ezután gondot vagy késést okozhat. Ez még csak lehetőség: feltételesen írd („ha …, akkor …”, „… lehet”), az elhangzott szavakkal. A döntéseket itt ne ismételd meg.")
P3 = P3.replace("Félek, hogy kevés lesz a szék.", "Félek, hogy a sátor nem érkezik meg időben, és akkor bent kell ülnünk.").replace("* Kevés lehet a szék.", "* Ha a sátor nem érkezik meg időben, bent kell ülni.")
P3 = P3.replace("Rövid, egyszerű, természetes magyar mondatokat írj", "Csak létező, hétköznapi magyar szavakat használj, lehetőleg a szövegben elhangzottakat. Rövid, egyszerű, természetes mondatokat írj")
assert P3.count("sátor nem érkezik meg") == 2 and "hétköznapi" in P3 and "csak lehetőség" in P3
SC = litert_lm.SamplerConfig
SET = {"t03": (dict(top_k=40, top_p=0.95, temperature=0.3), 2), "t01": (dict(top_k=10, top_p=0.9, temperature=0.1), 2), "moho": (dict(top_k=1, top_p=1.0, temperature=1.0), 1)}
which = sys.argv[3]
assert "Barta László.*teherautó" in T["JEG5"][2]
P4 = P3.replace("Ha a felelős vagy a határidő közben megváltozott, csak a végleges szerepeljen.",
  "Ha valaki átveszi más feladatát, csak az új felelős szerepeljen, a régi ne. Módosult határidőnél csak az új szerepeljen.")
P4 = P4.replace("**Nyitott kérdések:** minden, amit nyitva hagytak vagy későbbre halasztottak.",
  "**Nyitott kérdések:** minden, amiről azt mondták, hogy még nem döntöttek, nem tudják, vagy később térnek vissza rá. Ez ide kerül, nem a kockázatokhoz.")
P5 = P4.replace("Pál Rita keddig megrendeli a sátrat. ", "Pál Rita keddig megrendeli a sátrat. Rita beteg, ezért ezt Vida Márk veszi át. ").replace("* Pál Rita: megrendeli a sátrat – keddig", "* Vida Márk: megrendeli a sátrat – keddig")
assert P4 != P3 and "Vida Márk veszi" in P5 and "* Vida Márk" in P5 and "Ez ide kerül" in P4
SET = dict(top_k=10, top_p=0.9, temperature=0.1)
V = {"P3": P3, "P4": P4, "P5": P5}
with litert_lm.Engine(model, backend=litert_lm.Backend.CPU(), max_num_tokens=8192, enable_ynnpack=False) as e:
    def ask(prompt, seed=3, n=1500):
        with e.create_conversation(system_message=system, max_output_tokens=n, sampler_config=litert_lm.SamplerConfig(seed=seed, **SET)) as c:
            r = c.send_message(prompt)
        return "".join(p.get("text", "") for p in r["content"]).strip()
    T["STA2"] = ("""Kézni a heti megbeszélést. Jelen van Kelemen Judit, Barta László, Fekete Ádám és Örös Eszter. Három témák van, az új raktár, a céges autók és a tavaszi kiállítás. Kezdjük a raktárral. A költözést eredetileg február 9-ére terveztük, de a padló burkolása késik. Megállapodtunk, hogy február 23-án költözünk. Barta László megrendeli a teherautót január 20-áig. László közben jelezte, hogy a jövő héten szabadságú van, ezért ezt átveszi tőle Fekete Ádám. A határidő marad. Kelemen Judit január 15-ig elkészíti a leltárt. Attól tartunk, hogy a fűtés nem készül el időben, és akkor az érzékeny árut nem tudjuk átvinni. A második téma a céges autók. Két autónak márciusban lejár a műszaki vizsgája. Vörös Eszter február végéig időpontot foglal a szervizben. Felmerült, hogy vegyünk-e egy elektromos autót. Az ára 14 millió forint lenne. Erről ma nem döntöttünk. Előbb megvárjuk a pályázat kiírását. A harmadik a tavaszi kiállítás. Úgy döntöttünk, hogy részt veszünk rajta, legfeljebb 600 ezer forintos kerettel. Barta László a szabadsága után január 18-áig leadja a jelentkezést. Kelemen Judit minden pénteken beszámol az előkészületekről. Azt még nem tudjuk ki fog a standon dolgozni. A következő megbeszélés január 13-án, délután két órakor lesz. Köszönöm mindenkinek!""", T["JEG5"][1], T["JEG5"][2])
    RULE = " Csak a leiratban szereplő tényeket írd le, a neveket, dátumokat és összegeket pontosan. Rövid, hibátlan magyar sorokat írj. A felvételről és a tesztelésről szóló beszélgetést hagyd ki. Ne írj bevezetőt."
    FEL = """Gyűjtsd ki a megbeszélés leiratából az összes feladatot. Menj végig a leiraton mondatról mondatra. Feladat minden, amit valaki elvállalt, vagy amit rábíztak, az ismétlődő teendő is. Egy embernek több feladata is lehet.
Soronként egy feladat: * Teljes Név: mit csinál meg – határidő
Csak annak a neve álljon a sorban, akit a leirat a feladat elvégzőjeként megnevez. Ha valaki átveszi más feladatát, csak az új felelőst írd. Módosult határidőnél csak az új szerepeljen.

Példa. „Pál Rita keddig megrendeli a sátrat. Rita beteg, ezért ezt Vida Márk veszi át. Bíró Ádám hetente locsol. A sátor kék lesz.” Válasz:
* Vida Márk: megrendeli a sátrat – keddig
* Bíró Ádám: locsol – hetente
A példa adatait ne használd fel.
""" + RULE
    DON = """Gyűjtsd ki a megbeszélés leiratából a döntéseket. Döntés, amiben a résztvevők megállapodtak, amit elfogadtak vagy megszavaztak, és ami megváltozott (új időpont, keret, ár). Az okát és az összeget is írd oda. Egy ember személyes feladata nem döntés, és amiről nem döntöttek, azt hagyd ki.
Soronként egy döntés, így: * döntés
""" + RULE
    NOPLACE = lambda x: re.sub(r"\(.*?\)", "", x)
    tot = {}
    for title, (txt, good, bad) in T.items():
        base = ask(P4 + "\n\nSzöveg:\n" + txt)
        fel = ask(FEL + "\n\nLeirat:\n" + txt); don = ask(DON + "\n\nLeirat:\n" + txt)
        # a külön futtatott részek a közös összefoglaló megfelelő részének helyére kerülnek
        def put(t, head, body): return re.sub(r"(?s)(\*\*" + head + r":\*\*).*?(?=\n\*\*|$)", lambda m: m.group(1) + "\n" + body, t, count=1)
        sep = put(put(base, "Feladatok", fel), "Döntések", don)
        for label, out in (("egyben", base), ("külön", sep)):
            miss = [g for g in good if not re.search(g, out, re.I)]; wrong = [b for b in bad if re.search(b, out, re.I)]
            a = tot.setdefault(label, [0, 0, 0]); a[0] += len(good) - len(miss); a[1] += len(good); a[2] += len(wrong)
            print(f"### {label} {title}: {len(good)-len(miss)}/{len(good)} HIBÁS {wrong} hiányzik {miss}")
        m = re.search(r"(?s)\*\*Feladatok:\*\*(.*?)\*\*", base)
        print(f"--- egyben feladat:{m.group(1) if m else '?'}\n--- külön feladat:\n{fel}\n--- külön döntés:\n{don}\n", flush=True)
    print(f"### ÖSSZ {tot}", flush=True)
