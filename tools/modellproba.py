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

def split(text, n):
    out, cur = [], ""
    for s in re.split(r"(?<=[.!?])\s+", text):
        if cur and len(cur) + len(s) > n: out.append(cur); cur = ""
        cur += (" " if cur else "") + s
    return out + [cur]
SC = litert_lm.SamplerConfig
S03 = dict(top_k=40, top_p=0.95, temperature=0.3); GR = dict(top_k=1, top_p=1.0, temperature=1.0)
with litert_lm.Engine(model, backend=litert_lm.Backend.CPU(), max_num_tokens=8192, enable_ynnpack=False) as e:
    def ask(prompt, s, think=False, n=1500):
        kw = {"thinking_config": litert_lm.ThinkingConfig(True, 1500)} if think else {}
        with e.create_conversation(system_message=system, max_output_tokens=n + (1600 if think else 0), sampler_config=SC(seed=3, **s), **kw) as c:
            r = c.send_message(prompt); tok = getattr(c, "token_count", "?")
        return "".join(p.get("text", "") for p in r["content"]).strip(), tok
    LINES = [("* A fűtés késélyezése miatt az érzékeny árut nem tudják átvinni.", "késélyezése", "Attól tartunk, hogy a fűtés nem készül el időben, és akkor az érzékeny árut nem tudjuk átvinni."),
      ("**Lényeg:** A raktári program indulásának késleltése, a felhasználói útmutató elkészítése és az árajánlatok kérése volt a téma.", "késleltése", "A raktári program indulása január 22-ére csúszik, mert a győri hálózat még nem készült el. Kovács Anna január 19-ig megírja a felhasználói útmutatót."),
      ("* Melyik helyszínen legyen a kerékpártároló (udvar vagy pincé)?", "pincé", "Többen szeretnék az udvarra, mások a pincébe."),
      ("* Megállapodottuk, hogy a hirdetésre legfeljebb 150 ezer forintot költünk.", "Megállapodottuk", "Megállapodtunk, hogy a hirdetésre legfeljebb 150 ezer forintot költünk."),
      ("* Kovács Anna: megírja a felhasználói útutatót – január 19-ig", "útutatót", "Kovács Anna január 19-ig megírja a felhasználói útutatót.")]
    for line, w, src in LINES:
        t = time.time()
        out, tok = ask(f"""Ebben a sorban hibás szó van: „{w}”. Írd le újra a sort helyes, egyszerű magyarsággal. A jelentés, a nevek, a számok, a dátumok és a sor eleji jelölés maradjon. Csak az új sort írd le.

Eredeti szöveg: {src}

Javítandó sor: {line}""", GR, False, 150)
        print(f"### {name} UJRAIRAS {w} {time.time()-t:.0f} mp\n{line}\n=> {out}\n", flush=True)
