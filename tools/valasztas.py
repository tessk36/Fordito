import sys, re, litert_lm
C = [("Kelemen Judit minden pénteken beszámol az erőkészületekről.","erőkészületekről","előkészületekről",1),
("A raktár bűszaki vizsgája márciusban lejár.","bűszaki","műszaki",1),
("Szűcs Dóra megrendeli a porcokat és a pultot az új üzletbe.","porcokat","polcokat",1),
("A gyártó januárban torlódig, tavaly is hat hetet vártunk.","torlódig","torlódik",1),
("Barta László a szabadsága után leadja a jelentkezést, ezt elfogattuk.","elfogattuk","elfogadtuk",1),
("Kérek egy másik árajánlatot a rakógyűlés előtt a lépcsőház festésére.","rakógyűlés","lakógyűlés",1),
("A költsék április elsejétől nyolc százalékkal emelkedik.","költsék","költség",1),
("Januártól új félvételt indítunk két raktáros állásra.","félvételt","felvételt",1),
("A sportorvos szerint a térd porcai kopnak, ezért a porcokat kímélni kell.","porcokat","polcokat",0),
("Az adatbázis a bezáráskor automatikusan ment.","bezáráskor","lezáráskor",0),
("A megjegyezhető jelszó mindenkinek kényelmesebb.","megjegyezhető","megegyezhető",0),
("A képernyőn az állapotsora mindig látszik.","állapotsora","állapotkora",0),
("Két új kollégát felvitt a rendszerbe az adminisztrátor.","felvitt","felvett",0),
("A bank a kelettel határos megyékben nyit fiókot.","kelettel","kerettel",0),
("A tréner az edzésen a sportolók erőkészletét méri fel.","erőkészletét","árukészletét",0)]
def prompt(s,a,b): return f"A beszédfelismerő ezt a mondatot írta le egy megbeszélésen: „{s}”\n\nA(z) „{next(x for x in (a,b) if x in s)}” szó lehet félrehallás. Melyik szó illik a mondat értelméhez?\n1. {a}\n2. {b}\nCsak a számot írd le."
src=open("app/src/main/java/hu/orajegyzet/ai/GemmaEngine.kt",encoding="utf-8").read()
system="".join(re.findall(r'"((?:[^"\\]|\\.)*)"',re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n',src,re.S).group(1)))
print("### valasztas")
with litert_lm.Engine(sys.argv[1],backend=litert_lm.Backend.CPU(),max_num_tokens=4096,enable_ynnpack=False) as e:
    for order in (0,1):
        good=0
        for s,w,c,ans in C:
            a,b=(w,c) if order==0 else (c,w)
            with e.create_conversation(system_message=system,max_output_tokens=5,sampler_config=litert_lm.SamplerConfig(seed=3,top_k=10,top_p=0.9,temperature=0.1)) as k:
                r=k.send_message(prompt(s,a,b)); t=r["content"][0]["text"] if isinstance(r,dict) else str(r)
            d=re.search(r"\d",t); pick={"1":a,"2":b}.get(d.group() if d else "")
            ok=pick==(c if ans else w); good+=ok
            print("sorrend",order,"OK " if ok else "BAD",w,"->",pick,repr(t))
        print("sorrend",order,good,"/",len(C))
