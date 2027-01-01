import sys,re,litert_lm
src=open("app/src/main/java/hu/orajegyzet/ai/GemmaEngine.kt",encoding="utf-8").read()
system="".join(re.findall(r'"((?:[^"\\]|\\.)*)"',re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n',src,re.S).group(1)))
D={"01440.pdf":"Országgyűlési képviselő\nIromány száma: K/1440.\nBenyújtás dátuma: 2026-12-17 15:15\nÍrásbeli kérdés\nMinta Géza (független) képviselő az egészségügyi miniszterhez\nMikor indul el a városi rendelőintézet felújítása?\nTisztelt Miniszter Úr! A rendelőintézet épülete tíz éve nem kapott felújítást. Kérdezem, mikorra várható a munka kezdete, és mennyi forrás áll rendelkezésre?",
"szabalyzat_v3.docx":"12/2025. számú igazgatói utasítás\na szolgálati gépjárművek használatáról\n1. § Az utasítás hatálya a társaság valamennyi dolgozójára kiterjed.\n2. § A gépjárművet csak érvényes engedéllyel rendelkező dolgozó vezetheti.\n14. § Ez az utasítás 2026. január 1-jén lép hatályba.\nKelt: Szeged, 2025. december 10.",
"scan-ajanlat.pdf":"ÁRAJÁNLAT\nAjánlattevő: Fényes Festő Kft.\nAjánlat száma: FF-88/2026\nDátum: 2026. november 3.\nTárgy: lépcsőház festése, 420 m2\nNettó ár: 1 850 000 Ft. Az ajánlat 30 napig érvényes.",
"jegyzet.txt":"A pótszabadság számításának menete. Az alapszabadság húsz nap. Az életkor szerinti pótszabadság huszonöt éves kortól jár. Gyermekenként további napok járnak. A kiszámításhoz szükséges adatok: születési év, belépés napja, gyermekek száma."}
KINDS="jogszabály, utasítás, szabályzat, szerződés, ajánlat, kérelem, jelentés, kérdés, egyéb"
def P(n,t,topics): return f"Egy dokumentum elejét kapod. Töltsd ki az adatlapját pontosan ebben a hat sorban:\nCím: (rövid, beszédes cím a tárgyáról, legfeljebb 10 szó)\nTípus: (egy ezek közül: {KINDS})\nSzám: (az irat saját száma, ahogy a szövegben áll, vagy nincs)\nDátum: (a kelte vagy benyújtása ÉÉÉÉ-HH-NN alakban, vagy nincs)\nTartalom: (egy rövid mondat)\nTéma: (egy vagy két szó; ha illik, ezek közül: {topics})\nCsak azt írd, ami a szövegben szerepel.\n\nFájlnév: {n}\n\nSzöveg:\n{t}"
print("### adatlap")
with litert_lm.Engine(sys.argv[1],backend=litert_lm.Backend.CPU(),max_num_tokens=4096,enable_ynnpack=False) as e:
    for n,t in D.items():
        with e.create_conversation(system_message=system,max_output_tokens=200,sampler_config=litert_lm.SamplerConfig(seed=3,top_k=10,top_p=0.9,temperature=0.1)) as k:
            print("V ==",n)
            for l in k.send_message(P(n,t,"Illetmény, Vám, Járművek"))["content"][0]["text"].splitlines(): print("V",l)
