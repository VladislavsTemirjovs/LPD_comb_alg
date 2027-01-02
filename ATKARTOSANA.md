# Testu un eksperimentu atkārtošana

Šajā failā ir aprakstīts, kā atkārtot projekta automatizētos testus, Docker pārbaudi un visus
[`benchmarks/RESULTS.md`](benchmarks/RESULTS.md) rezultātus. Komandas atbilst tām, ar kurām rezultāti iegūti.
Parametri ir pārbaudīti pēc rezultātu CSV kolonnām un `*.env.json` manifestiem. Īsāka angliska rīku uzziņa ir
[`benchmarks/README.md`](benchmarks/README.md). Cik ilgi aizņem katrs solis, ir 7. sadaļā.

## 0. Kas nepieciešams

| Rīks | Versija | Kam |
|---|---|---|
| Java (JDK) | 21 | servera testi un benchmark rīki; Maven Wrapper (`mvnw`, `mvnw.cmd`) ir repozitorijā |
| Node.js | 22 (tā izmantota Docker būvējumā) | lietotāja saskarnes testi un būvējums |
| Python | 3 ar `numpy` un `scipy` | D6 kalibrācija un statistika (`calibrate.py`, `compare.py`, `compare_nb.py`); `analyze.py` un `compare_rever.py` izmanto tikai standarta bibliotēku |
| Docker | jebkura aktuāla | gatavā attēla palaišana |
| Timefold Solver Enterprise licence | derīgs `timefold-license.pem` | skatīt zemāk |

**Licence.** Repozitorijā un Docker attēlā licences nav. Timefold to meklē šādā secībā (pietiek ar vienu):

1. mainīgais `TIMEFOLD_LICENSE` ar visu PEM tekstu;
2. mainīgais `TIMEFOLD_LICENSE_PATH` ar faila absolūto ceļu;
3. fails `<lietotāja mājas mape>/timefold-license.pem`.

Skatīt arī [`.env.example`](.env.example). Licences failu nekad nekomitē.

**Windows.** Komandas zemāk ir bash sintaksē. Windows tās palaiž Git Bash; tā iegūti arī oriģinālie rezultāti.
PowerShell neizvērš `*.json` šablonus Java argumentos. Klašu ceļa atdalītājs Windows ir `;`, Linux un macOS — `:`.

```bash
git clone https://github.com/VladislavsTemirjovs/LPD_comb_alg.git
cd LPD_comb_alg
```

## 1. Automatizētie testi

```bash
cd backend
./mvnw -B test            # Windows cmd/PowerShell: mvnw.cmd -B test
cd ..
```

Sagaidāmais rezultāts: **305 testi, 0 kļūdu** (JUnit 5).

Testi aptver:
- domēnu un hard/soft ierobežojumus (Timefold `ConstraintVerifier`);
- novērtējuma kešu un kaujas simulatora determinismu;
- REST API;
- benchmark rīkus.

`ScenarioGeneratorTest` pārģenerē instanču kopu un salīdzina to ar komitētajiem failiem baits pret baitu. Testi
pieņem, ka licence ir pieejama: `LayoutControllerTest` pārbauda arī Enterprise funkciju „score analysis”.

```bash
cd frontend
npm ci
npm test                  # Vitest: 48 testi
npm run build             # vue-tsc tipu pārbaude + Vite būvējums
cd ..
```

Abi bloki sākas un beidzas repozitorija saknē (`LPD_comb_alg/`).

## 2. Sistēmas palaišana un funkcionālā pārbaude (Docker)

Publicētais attēls ir `vladislavstemirjovs/tower-defense-optimizer:1.5.0` (`latest` norāda uz to pašu attēlu).

```bash
docker run --rm -p 8081:8080 \
  -v /ceļš/uz/timefold-license.pem:/run/secrets/timefold-license.pem:ro \
  vladislavstemirjovs/tower-defense-optimizer:1.5.0
```

Vienkāršāk ir ar skriptu. Tas pats atrod licenci `~/timefold-license.pem`, izvēlas brīvu portu no 8081 un gaida,
līdz serveris atbild:

```bash
bash scripts/run-docker.sh                                    # Linux, macOS, Git Bash, WSL
powershell -ExecutionPolicy Bypass -File scripts\run-docker.ps1   # Windows PowerShell
```

Lietotāja saskarne pēc palaišanas ir pieejama adresē `http://localhost:8081`.

Pamatfunkcijas pārbauda dūmu tests (vajag `curl`):

```bash
bash scripts/docker-smoke.sh http://localhost:8081
```

Sagaidāmais rezultāts: **7/7**. Tests pārbauda:
- servera un saskarnes pieejamību;
- scenāriju katalogu;
- optimizācijas palaišanu un risinājuma iegūšanu;
- score analīzi;
- kaujas simulāciju.

Bez licences risināšana un kauja strādā, bet score analīze atgriež 503, tāpēc pilnai pārbaudei vajag licenci.

Roku pārbaudes piemēri T1–T11 ar sagaidāmajiem rezultātiem ir [`README.md`](README.md), sadaļā „Testa piemēri caur UI”.

## 3. Benchmark rīku sagatavošana

Benchmark rīkiem web serveris nav vajadzīgs: tie darbojas no nokompilētām servera klasēm.

```bash
cd backend                                     # no repozitorija saknes
./mvnw -B -q compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt -Dmdep.includeScope=runtime
CP="target/classes;$(cat target/cp.txt)"       # Linux/macOS: "target/classes:$(cat target/cp.txt)"
J="java -Xmx8g -Dtd.cache.dir=../benchmarks/cache -cp $CP"
OUT=../benchmarks/atkartojums                  # atkārtojuma rezultātu mape (nav oriģinālo failu vietā)
mkdir -p $OUT
```

Visas komandas zemāk palaiž no mapes `backend/`.

**Novērtējuma kešs.** Viļņu un pāru tabulas (S4, S5, S8) tiek aprēķinātas vienreiz katrai instancei un saglabātas
mapē `benchmarks/cache/` (to neglabā gitā). Keša atslēga ir scenārija, noteikumu un mērķēšanas paraksts. Pirmā
palaišana aprēķina tabulas, nākamās tās ielādē. Tāpēc risinātāja laikos priekšaprēķins nekad nav iekļauts; to
atsevišķi uzrāda `prepareMs` kolonna un `InstanceProfiler`.

> **Svarīgi:** `BenchmarkRunner` **papildina** esošu CSV un izlaiž jau izpildītos palaidienus, lai pārtraukumu
> varētu turpināt. Tāpēc atkārtojumu vienmēr raksti jaunā failā (`$OUT/...`), nevis oriģinālajā.
> Katram izvades failam blakus tiek ierakstīts `<fails>.env.json`: argumenti, pavedieni, sienas laiks, JVM, OS,
> procesora modelis, Timefold versija un git commit. Tajā nav resursdatora, lietotāja, vides mainīgo vai licences.

**Datu kopas.**

| Kopa | Instances | Sēklas un loma |
|---|---|---|
| `datasets/d1` | 5 klases (XS, S, M, L, XL) × 5 sēklas | 1–2 train, 3 validation, 4–5 test |
| `datasets/d6` | papildinājums D6 kalibrācijai | 6–8 train-ext; 11–15 neredzētā kopa **test2** |

Klases pēc kartes izmēra: XS 8×8, S 12×12, M 16×16, L 24×24, XL 32×32. Sīkāk skatīt
[`datasets/README.md`](datasets/README.md).

**Vienotie gājienu limiti.** Visos „vienāda novērtēto gājienu skaita” eksperimentos izmanto vienu un to pašu limitu
parametru:

```bash
MOVES=xs=250000,s=850000,m=1100000,l=1500000,xl=1500000
```

## 4. Ātrā reproducējamības pārbaude (ap 1–2 minūtēm)

Ja laika ir maz, atkārto vienu gājienu kontrolētu eksperimenta daļu un salīdzini to ar oriģinālu. Piemēram, D2 XS
klasi (4 algoritmi × 5 kartes × 5 sēklas = 100 palaidieni):

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d2-moves-xs.csv --control moves --limit $MOVES \
   --algorithms LA,HC,TS,SA --inits CH --seeds 0,1,2,3,4 --threads 8 --weights PROFILE_S1_S8 --tag d2-moves \
   ../datasets/d1/d1-xs-*.json
python ../benchmarks/rever/compare_rever.py moves ../benchmarks/results/d2-moves-xs-s.csv $OUT/d2-moves-xs.csv
```

Sagaidāmais rezultāts ir `rows: 100 re-run, identical 100, different 0, not in original 0`. Oriģinālajā datorā
(8 pavedieni, kešs jau aprēķināts) tas aizņēma 74 s.

Skripts salīdzina visas kolonnas, kas nav atkarīgas no datora ātruma:
- score;
- gājienu skaitu;
- torņu izvietojumu;
- kaujas rezultātu.

Tas neņem vērā tikai laika kolonnas (`timeMs`, `timeToBestMs`, `movesPerSec`, `prepareMs`).

## 5. Visi eksperimenti un to rezultātu faili

Tabulā katrs `RESULTS.md` rezultāts ir sasaistīts ar failu un komandu. Komandas dotas zem tabulas.

| § RESULTS.md | Eksperiments | Oriģinālais fails | Kontrole | Reproducējams bit-precīzi | Ilgums* |
|---|---|---|---|---|---|
| — | D1 instanču ģenerēšana | `datasets/d1/*.json`, `datasets/d6/*.json` | sēkla | jā (to pārbauda tests) | 2 s |
| 1 | D2 algoritmi, vienāds laiks | `results/d2-time.csv` | laiks | **nē** (atkarīgs no datora) | 2,3 h (1 pavediens) |
| 1 | D2 algoritmi, vienādi gājieni | `results/d2-moves-{xs-s,m,l-xl}.csv` | gājieni | jā | 47 min |
| 1 | D2 sākuma risinājumi | `results/d2-init.csv` | gājieni | jā | 23 min |
| 2 | D4 precīzais optimums (XS) | `results/d4-exact-xs.csv` | pilna pārlase | jā | 0,5–4 min |
| 2 | D4 kaujas references meklēšana | `results/d4-battle-oracle-xs.csv` | sēkla 42 | jā | 15 min |
| 3 | D3 svaru kalibrācija | `d3/d3-{train-xs-s-m,train-l-xl,validation,test}.csv` | gājieni | jā | 1,2 h |
| 4 | D6a izvietojumu paraugi | `d6/d6-samples-{d1,d6}.csv` | gājieni, sēkla | jā | 37 min (4 pavedieni) |
| 4 | D6b regresijas kalibrācija | `d6/calibration.json` | sēkla 42 | jā | 3 min |
| 4 | D6c validācija un jutīgums | `d6/d6c-*.csv` | gājieni | jā | 45 min |
| 4 | **D6d neredzētā test2 kopa** | `d6/d6d-test2.csv` | gājieni | jā | 1,2 h |
| 5 | P1 apkārtņu salīdzinājums | `p1/p1n-test2.csv` | gājieni | jā | 47 min |
| 6 | R-VER atkārtota pārbaude | `rever/*` | — | — | — |
| 6b | AUTO robeža (20×20) | `boundary/m20.csv` | gājieni | jā | 29 min (4 pavedieni) |

Faili ir norādīti attiecībā pret mapi `benchmarks/`.

\* Oriģinālajā datorā ar 8 pavedieniem (ja nav norādīts citādi) un jau aprēķinātu novērtējuma kešu. Tukšai
keša mapei klāt nāk 10–17 min. Kā novērtēts un sīkāks sadalījums — 7. sadaļā.

### D1 — instances

```bash
$J lv.towerdefense.bench.ScenarioGenerator $OUT/d1            # salīdzini ar ../datasets/d1 (arī manifest.json SHA-256)
$J lv.towerdefense.bench.ScenarioGenerator $OUT/d6 d6
diff -r $OUT/d1 ../datasets/d1 && echo "d1 identisks"
```

### D2 — algoritmu salīdzinājums (§1)

Vienāds sienas laiks. To palaiž **vienu pašu**, ar vienu pavedienu un bez citas slodzes datorā. Rezultāti atšķirsies
atkarībā no procesora. Salīdzina sadalījumus, nevis rindas:

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d2-time.csv --control time \
   --limit xs=5,s=10,m=15,l=20,xl=30 --algorithms LA,HC,TS,SA,CH_ONLY --inits CH --seeds 0,1,2,3,4 \
   --weights PROFILE_S1_S8 --tag d2-time ../datasets/d1/*.json
python ../benchmarks/rever/compare_rever.py time ../benchmarks/results/d2-time.csv $OUT/d2-time.csv
```

Vienāds novērtēto gājienu skaits (var palaist paralēli). Sadalījums pa failiem ir tāds pats kā oriģinālā, lai katru
failu varētu salīdzināt atsevišķi:

```bash
d2moves() {    # $1 = faila daļa nosaukumā, pārējie = instances
  N=$1; shift
  $J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d2-moves-$N.csv --control moves --limit $MOVES \
     --algorithms LA,HC,TS,SA --inits CH --seeds 0,1,2,3,4 --threads 8 --weights PROFILE_S1_S8 --tag d2-moves "$@"
  python ../benchmarks/rever/compare_rever.py moves ../benchmarks/results/d2-moves-$N.csv $OUT/d2-moves-$N.csv
}
d2moves xs-s ../datasets/d1/d1-{xs,s}-*.json
d2moves m    ../datasets/d1/d1-m-*.json
d2moves l-xl ../datasets/d1/d1-{l,xl}-*.json
```

Sākuma risinājumi (XS–M). Sākumi: CH, pašu greedy un sēklots nejaušs derīgs izvietojums. `INIT_ONLY` ir sākuma
izvietojums bez meklēšanas; tas pieņem tikai `GREEDY` un `RANDOM`. Deterministiskais `GREEDY` tiek palaists ar
vienu sēklu. Tāpēc ir divas komandas vienā failā (kopā 540 rindas):

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d2-init.csv --control moves --limit $MOVES \
   --algorithms LA,TS --inits CH,GREEDY,RANDOM --seeds 0,1,2,3,4 --threads 8 \
   --weights PROFILE_S1_S8 --tag d2-init ../datasets/d1/d1-{xs,s,m}-*.json
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d2-init.csv --control moves --limit $MOVES \
   --algorithms INIT_ONLY --inits GREEDY,RANDOM --seeds 0,1,2,3,4 --threads 8 \
   --weights PROFILE_S1_S8 --tag d2-init ../datasets/d1/d1-{xs,s,m}-*.json
python ../benchmarks/rever/compare_rever.py moves ../benchmarks/results/d2-init.csv $OUT/d2-init.csv
```

Kopsavilkuma tabulas (gap līdz labākajam zināmajam, trāpījumi, viļņi):

```bash
python ../benchmarks/analyze.py algorithms ../benchmarks/results/d2-time.csv
python ../benchmarks/analyze.py inits ../benchmarks/results/d2-init.csv
python ../benchmarks/analyze.py correlation ../benchmarks/results/d2-time.csv
```

### D4 — precīzais optimums un kaujas reference (§2)

`ExactEnumerator` izskaita visus derīgos izvietojumus (23–32 miljoni katrā XS kartē). Palaiž katram svaru profilam:

```bash
for W in PROFILE_S1_S3 PROFILE_S1_S5 PROFILE_S1_S7 PROFILE_S1_S8; do
  $J lv.towerdefense.bench.ExactEnumerator --weights $W ../datasets/d1/d1-xs-*.json
done > $OUT/d4-exact-xs.csv
$J lv.towerdefense.bench.BattleOracle --restarts 8 --seed 42 ../datasets/d1/d1-xs-*.json > $OUT/d4-battle-oracle-xs.csv
```

Oriģinālais `d4-exact-xs.csv` ir salikts no vairākiem palaidieniem, tāpēc tajā vairākkārt atkārtojas virsraksta
rinda. Tam ir arī viens papildu vektors `S1=2,S2=1,S3=1,S4=4,S5=7,S6=0,S7=4,S8=0`: to palaiž ar
`--weights S1=2,S2=1,S3=1,S4=4,S5=7,S6=0,S7=4,S8=0`. `PROFILE_S1_S8` optimumi tajā ir tikai divām kartēm; visas
piecas (viļņi 28/30/29/30/28) ir pārbaudītas R-VER ([`RESULTS.md` §6](benchmarks/RESULTS.md)). Salīdzina kolonnas
`bestSoft`, `optimalLayouts`, `layout` un `waves`. Kolonna `ms` ir laiks.

### D3 — svaru kalibrācija ar nejaušu meklēšanu (§3)

Kandidātu kopa `d3/candidates-w42.txt` satur 112 vektorus: 4 profilus, 8 atsevišķus kritērijus un 100 nejaušus
simpleksa punktus. To ģenerē `WeightCandidates 100 42`. Trīs posmi: train, validation, test. Nākamā posma
kandidātu faili jau ir repozitorijā:

```bash
$J lv.towerdefense.bench.WeightCandidates 100 42 > $OUT/candidates-w42.txt       # = d3/candidates-w42.txt
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d3-train-xs-s-m.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0 --threads 8 --weights-file ../benchmarks/d3/candidates-w42.txt \
   --tag d3-train ../datasets/d1/d1-{xs,s,m}-s[12].json
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d3-train-l-xl.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0 --threads 8 --weights-file ../benchmarks/d3/candidates-stageB.txt \
   --tag d3-train ../datasets/d1/d1-{l,xl}-s[12].json
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d3-validation.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0,1,2 --threads 8 --weights-file ../benchmarks/d3/candidates-validation.txt \
   --tag d3-val ../datasets/d1/d1-*-s3.json
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d3-test.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0,1,2,3,4 --threads 8 --weights-file ../benchmarks/d3/candidates-test.txt \
   --tag d3-test ../datasets/d1/d1-*-s[45].json
python ../benchmarks/analyze.py weights ../benchmarks/d3/d3-train-*.csv --top 15
```

### D6 — svaru kalibrācija no datiem un neatkarīgais tests (§4)

**D6a izvietojumu paraugi.** Katrai kartei ģenerē:
- 300 nejaušus izvietojumus;
- 40 īsu risinātāja palaidienu gala izvietojumus;
- 5 derīgas izmaiņas katram risinātāja izvietojumam.

Katram izvietojumam saglabā f1…f8 un pilnas 50 viļņu kaujas rezultātu.

```bash
$J lv.towerdefense.bench.LayoutSampler --out $OUT/d6-samples-d1.csv --random 300 --solver 40 --neighbors 5 \
   --threads 4 ../datasets/d1/*.json
$J lv.towerdefense.bench.LayoutSampler --out $OUT/d6-samples-d6.csv --random 300 --solver 40 --neighbors 5 \
   --threads 4 ../datasets/d6/d1-*-s[678].json
python ../benchmarks/rever/compare_rever.py samples ../benchmarks/d6/d6-samples-d1.csv $OUT/d6-samples-d1.csv
```

**D6b ranžēšanas regresija.** Aprēķina korelācijas, VIF, pāru loģistisko regresiju ar bootstrap ticamības
intervāliem, CRITIC/entropiju un leave-one-class-out:

```bash
cd ../benchmarks
python d6/calibrate.py d6/d6-samples-d1.csv d6/d6-samples-d6.csv --boot 200 --out atkartojums/calibration.json
cmp atkartojums/calibration.json d6/calibration.json && echo "calibration.json identisks"
cd ../backend
```

**D6c validācija un jutīgums.** Izmanto validācijas kartes (d1 sēklas 4–5):

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d6c-validation.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0,1,2,3,4 --threads 8 --weights-file ../benchmarks/d6/weights-d6c.txt \
   --tag d6c ../datasets/d1/d1-*-s[45].json
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d6c-sens.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0,1,2 --threads 8 --weights-file ../benchmarks/d6/weights-d6c-sens.txt \
   --tag d6c-sens ../datasets/d1/d1-*-s[45].json
```

`d6c-class.csv` katrai klasei izmanto savu vektoru (leave-one-class-out pārbaude). Vektori ir faila `weights`
kolonnā un `calibration.json` laukā `leaveOneClassOut`. `d6c-repro.csv` pārbauda, ka D3 atsauces rindas atkārtojas.
Tā ir viena sēkla (0) ar `PROFILE_S1_S8` uz tām pašām 10 kartēm.

**D6d galvenais neatkarīgais tests: test2, 25 kartes × 5 sēklas × 9 vektori.** Kopu test2 neredzēja neviena
kalibrācija, pirms svari tika iesaldēti:

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/d6d-test2.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0,1,2,3,4 --threads 8 --weights-file ../benchmarks/d6/weights-d6d.txt \
   --tag d6d ../datasets/d6/d1-*-s1[1-5].json
python ../benchmarks/rever/compare_rever.py moves ../benchmarks/d6/d6d-test2.csv $OUT/d6d-test2.csv
python ../benchmarks/d6/compare.py --labels ../benchmarks/d6/labels-d6.txt --baseline S1-S8 $OUT/d6d-test2.csv
```

`compare.py` izvada:
- vidējos rādītājus pa klasēm;
- Friedman testu;
- Wilcoxon testu ar Holm korekciju;
- bootstrap ticamības intervālu pret vienādiem svariem.

Tā ir §4 pēdējā tabula.

### P1 — lokālās meklēšanas apkārtnes (§5)

Vienāds gājienu budžets uz test2. Atšķiras tikai gājienu kopa:
- `FULL` — piegādātā konfigurācija;
- `NO_SYNERGY` — bez SynergyMove;
- `NEARBY` — ar NearbyMove;
- `CHANGE_ONLY` — tikai viena maiņa.

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/p1n-test2.csv --control moves --limit $MOVES \
   --algorithms TS --inits CH --seeds 0,1,2,3,4 --threads 8 --weights PROFILE_REG \
   --neighborhoods FULL,NO_SYNERGY,NEARBY,CHANGE_ONLY --tag p1n ../datasets/d6/d1-*-s1[1-5].json
python ../benchmarks/p1/compare_nb.py $OUT/p1n-test2.csv
```

### AUTO algoritma robeža (§6b)

Piecas 20×20 kartes un iebūvētā `v08` karte, Tabu Search pret Simulated Annealing. Kartes ir
`benchmarks/boundary/maps/`:

```bash
$J lv.towerdefense.bench.BenchmarkRunner --out $OUT/m20.csv --control moves --limit m20=1300000,v08=1300000 \
   --algorithms TS,SA --inits CH --seeds 0,1,2,3,4 --threads 4 --weights PROFILE_REG --tag boundary \
   ../benchmarks/boundary/maps/*.json
python ../benchmarks/rever/compare_rever.py moves ../benchmarks/boundary/m20.csv $OUT/m20.csv
```

### Precomputation izmaksas

`InstanceProfiler <sekundes> <instances>` katrai instancei izvada:
- tabulu aprēķina laiku un simulāciju skaitu;
- atmiņu;
- vienu references palaidienu;
- kauju.

Piemēram, M klasei ar 10 s references palaidienu:

```bash
$J lv.towerdefense.bench.InstanceProfiler 10 ../datasets/d1/d1-m-*.json
```

Lai mērītu aprēķinu, nevis ielādi, palaid ar tukšu keša mapi (`-Dtd.cache.dir=` uz jaunu mapi).

## 6. Ko sagaidīt un kā interpretēt atšķirības

- **Gājienu kontrolēti eksperimenti** ir deterministiski. Ar to pašu kodu, instancēm, svariem un sēklām rindām
  jābūt identiskām: score, gājieni, izvietojums, viļņi, bāzes HP. To apstiprināja atkārtotā pārbaude R-VER
  ([`RESULTS.md` §6](benchmarks/RESULTS.md)):
  - D6d 250/250 rindas;
  - D2 200/200 rindas;
  - D6a 1 080/1 080 rindas;
  - `calibration.json` 0 atšķirību;
  - precīzie optimumi sakrīt.

  Pavedienu skaits (`--threads`) rezultātu neietekmē, jo katrs palaidiens izmanto vienu risinātāja pavedienu.
- **Vienāda laika eksperimenti** nav reproducējami pa rindām. Atkārtojumā tajā pašā datorā XS klasē tika novērtēts
  2,2–2,3× vairāk gājienu sekundē nekā oriģinālā. Vidējais soft score tomēr mainījās ne vairāk kā par 0,07 %, bet
  vidējie viļņi — ne vairāk kā par 0,12. Tāpēc galvenais salīdzinājums ir pie vienāda gājienu skaita, bet laika
  eksperiments ir papildu.
- **Sienas laiki** (`timeMs`, `movesPerSec`, `prepareMs`) ir atkarīgi no datora un slodzes. Oriģinālā vide:
  - Intel i5-1335U (12 loģiskie kodoli), 16 GB RAM;
  - Windows 11, OpenJDK 21.0.13, Timefold Solver Enterprise 2.9.0;
  - `-Xmx8g`.
- **Ilgums:** skatīt 7. sadaļu.
- Ja gājienu kontrolēta rinda atšķiras, pārbaudi:
  - vai kods atbilst tam pašam commit: `git rev-parse HEAD` salīdzini ar `gitCommit` un `gitDirty` laukiem
    `<fails>.env.json` manifestā. Faili, kas rakstīti pirms R-VER (2026-12-29), manifesta nav; to koda versija
    norādīta [`RESULTS.md`](benchmarks/RESULTS.md);
  - vai instanču faili nav mainīti (`manifest.json` SHA-256);
  - vai `--limit`, `--weights` un `--neighborhoods` ir tie paši.

## 7. Aptuvenais ilgums

Ilgumi attiecas uz oriģinālo datoru: Intel i5-1335U, 12 loģiskie kodoli, 16 GB RAM.

**Kā novērtēts.** Katrā rezultātu CSV rindā ir saglabāts risinātāja laiks `timeMs`. Ilgums ir šo laiku summa,
dalīta ar pavedienu skaitu. Metode pārbaudīta pret izmērītiem atkārtojumiem (R-VER):

| Atkārtojums | Novērtēts | Izmērīts |
|---|---:|---:|
| D2 XS+S | 7,5 min | 7,7 min |
| D6d, 2 vektori | 20,6 min | 21 min |
| AUTO robeža | 28 min | 29 min |

Testi, LayoutSampler, instanču ģenerēšana un precīzais optimums izmērīti atsevišķi 2027-01-02.

Ja datorā ir mazāk kodolu, samazini `--threads`. Ar 4 pavedieniem 8 pavedienu eksperimenti ilgst apmēram divreiz
ilgāk. Ātrāks procesors ilgumu saīsina. Gājienu kontrolēto eksperimentu rezultāti no tā nemainās.

**Testi un sistēma**

| Solis | Ilgums |
|---|---:|
| `./mvnw test` (305 testi) | ap 5–10 min (izmērīts 9 min, dators vienlaikus bija noslogots) |
| `npm test` (48 testi) + `npm run build` | ap 1 min (Vitest 30–70 s, būvējums 21 s) |
| `npm ci`, pirmā Maven kompilācija, `docker pull` | atkarīgs no tīkla (lejupielāde; nav mērīts) |
| Klašu ceļa izveide (3. sadaļa, atkārtoti) | < 1 min |

**Novērtējuma kešs tukšai mapei (vienu reizi katrai instancei).** Vidēji vienai kartei, pēc `InstanceProfiler`
mērījumiem `d6/d6-profile-*.csv`:

| Klase | Laiks vienai kartei |
|---|---:|
| XS | 1–2 s |
| S | 8–10 s |
| M | 24–29 s |
| L | 38–42 s |
| XL | 49–59 s |

Kopā d1 (25 kartes) aizņem ap 10 min, d6 (40 kartes) ap 17 min. Pēc tam tabulas ielādē no diska, un tās
nākamajos eksperimentos vairs netiek rēķinātas.

**Eksperimenti (kešs jau aprēķināts)**

| Eksperiments | Palaidieni | Pavedieni | Ilgums |
|---|---:|---:|---:|
| Ātrā pārbaude (4. sadaļa) | 100 | 8 | 74 s (izmērīts) |
| D1 instanču ģenerēšana (d1 + d6) | — | 1 | 2 s (izmērīts) |
| D2 vienāds laiks | 525 | **1** (obligāti) | ap 2,3 h |
| D2 vienādi gājieni: XS+S / M / L+XL | 200 / 100 / 200 | 8 | 9 / 10 / 28 min, kopā ap 47 min |
| D2 sākuma risinājumi | 540 | 8 | ap 23 min |
| D4 precīzais optimums, 4 profili | 20 | 1 | 0,5–4 min (skatīt piezīmi) |
| D4 kaujas references meklēšana | 5 | 1 | ap 15 min |
| D3 train XS–M / train L–XL / validation / test | 672 / 92 / 135 / 250 | 8 | 37 / 12 / 9 / 14 min, kopā ap 1,2 h |
| D6a paraugi `d6-samples-d1` (25 kartes) | — | 4 | ap 23 min |
| D6a paraugi `d6-samples-d6` (15 kartes) | — | 4 | ap 14 min |
| D6b `calibrate.py` | — | 1 | ap 3 min (izmērīts 160 s) |
| D6c validācija / jutīgums / klases / repro | 200 / 420 / 50 / 10 | 8 | 14 / 27 / 4 / 1 min, kopā ap 45 min |
| **D6d test2** (9 vektori) | 1 125 | 8 | ap 1,2 h |
| P1 apkārtnes | 500 | 8 | ap 47 min |
| AUTO robeža | 60 | 4 | ap 29 min (izmērīts) |

Precīzā pārlase: ar gala kodu viens profils (5 XS kartes) izmērīts 7 s, R-VER 9 s, tātad 4 profili ap 0,5 min.
[`RESULTS.md` §2](benchmarks/RESULTS.md) minētās 6–13 s vienai kartei ir sākotnējais mērījums. Pēc tā 20 pārlases
aizņemtu 2–4 min, tāpēc augšējā robeža ir 4 min. Ja keša mape ir tukša, klāt nāk XS tabulu aprēķins (1–2 s vienai
kartei).

D6a laiks izmērīts ar 4 pavedieniem vienai kartei: XS 12 s, S 44 s, M 65 s, L 76 s, XL 82 s. Kopējais novērtējums ir
šo laiku summa pa kartēm.

**Kopā.** Visu secīgi vienā datorā palaist aizņem ap **9–10 stundām**. No tām 2,3 h ir D2 vienāda laika
eksperiments, kas jāpalaiž vienam pašam bez citas slodzes. Pārējos var palaist pa daļām, piemēram, pa nakti.
