# Tower Defense — aizsardzības torņu izvietojuma optimizācija

Kursa projekts: Spring Boot + Timefold Solver tīmekļa serviss, kas atrod labāko torņu izvietojumu Tower Defense kartei.
Torņus uzbūvē vienreiz pirms 1. viļņa, un tie paliek nemainīgi visus 50 viļņus. Izvietojumu vērtē ar score
(hard + soft) un pēc tam pārbauda ar neatkarīgu, deterministisku kaujas simulāciju. Vue UI rāda karti, score
skaidrojumu un kaujas atskaņošanu.

**Tehnoloģijas:** Java 21, Spring Boot 4.2.1, Timefold Solver Enterprise 2.9.0, Maven Wrapper, Vue 3 + Vite, Docker.

**Saites:** GitHub — https://github.com/VladislavsTemirjovs/LPD_comb_alg ·
Docker Hub — https://hub.docker.com/r/vladislavstemirjovs/tower-defense-optimizer

| Mape | Saturs |
|---|---|
| `backend/` | domēns, score (Constraint Streams), solver, kaujas simulators, REST API, benchmark rīki (`bench/`) |
| `frontend/` | Vue 3 UI: iestatījumi, karte, score sadalījums, manuāla izvietošana, kaujas atskaņošana |
| `datasets/` | ģenerētās instances: `d1` (XS–XL, sēklas 1–5), `d6` (sēklas 6–8 un neredzētā testa kopa test2, sēklas 11–15), `examples/` (lietotāja kartes piemērs) |
| `benchmarks/` | benchmark rezultāti (CSV), analīzes skripti, [`RESULTS.md`](benchmarks/RESULTS.md), [`README.md`](benchmarks/README.md) |

## Palaišana

### A. Docker (UI un API vienā konteinerī)

Timefold Enterprise licence attēlā **nav iekļauta**, to pievieno palaišanas brīdī:

```bash
docker run --rm -p 8081:8080 \
  -v /ceļš/uz/timefold-license.pem:/run/secrets/timefold-license.pem:ro \
  vladislavstemirjovs/tower-defense-optimizer:1.5.0
# atver http://localhost:8081
```

Vienkāršāk ar skriptu: tas pats atrod licenci (`~/timefold-license.pem`), izvēlas brīvu portu no 8081 un
gaida, kamēr serveris atbild:

```bash
bash scripts/run-docker.sh                                          # Linux, macOS, WSL, Git Bash
powershell -ExecutionPolicy Bypass -File scripts\run-docker.ps1     # Windows PowerShell
```

Licenci citā vietā norāda ar argumentu: `bash scripts/run-docker.sh /ceļš/uz/timefold-license.pem` vai
`scripts\run-docker.ps1 -License C:\ceļš\timefold-license.pem`.

Ar `docker run` tieši: `/ceļš/uz/timefold-license.pem` aizstāj ar īsto licences faila ceļu; WSL tas ir, piemēram,
`/mnt/c/Users/<lietotājs>/timefold-license.pem`. Ja ports 8081 ir aizņemts, maini kreiso skaitli, piemēram,
`-p 8091:8080` → http://localhost:8091.

Licenci var padot arī kā tekstu: `-e TIMEFOLD_LICENSE="$(cat timefold-license.pem)"`. Vēl viena iespēja ir
`docker compose up --build`, kas ceļu nolasa no `.env` (skat. `.env.example`). Lokāls build:
`docker build -t tower-defense-optimizer .`

**Bez licences** strādā risināšana, kauja un atskaņošana. Score skaidrojums (*Novērtēt* manuālajā izvietošanā un
*Timefold detaļas*) izmanto Timefold „Score analysis”, kas ir Enterprise funkcija, tāpēc bez licences tas atgriež
kļūdu (HTTP 503 ar paskaidrojumu). Šādā gadījumā UI augšā rāda brīdinājumu, serveris startējot ieraksta WARN
žurnālā, un `GET /api/info` atgriež `scoreAnalysis: false`. Pārbaude, ka konteiners strādā: `scripts/docker-smoke.sh http://localhost:8081`.

### B. Izstrādes režīms

```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8081
cd frontend && npm install && BACKEND_URL=http://localhost:8081 npm run dev   # http://localhost:5173
```

## Modelis īsumā

- **Plānošanas mainīgais:** katram no `maxTowers` slotiem ir opcija (šūna × torņa tips) vai `EMPTY`.
- **Torņi:** Archer 50, Cannon 100, Magic 90, Ice 70.
- **Ienaidnieki:** Normal, Fast, Armored, Tank.
- **Hard ierobežojumi:** H1 divi torņi vienā šūnā; H2 budžets; H3 torņu skaits (fiksēti sloti); H4 lietotāja izvēlētie
  torņu tipi un to maksimālais skaits.
- **Soft kritēriji** (normalizēti; Σ (w/Σw)·kritērijs/U·10⁶):

| | Kritērijs | | Kritērijs |
|---|---|---|---|
| S1 | ceļa šūnas torņu rādiusā (summa pa torņiem) | S5 | torņa efektivitāte 50. vilnī (priekšaprēķins) |
| S2 | vājāk aizsargātā maršruta pārklājuma daļa | S6 | unikāli pārklātās ceļa šūnas |
| S3 | uzbrukuma leņķis pret kustības virzienu | S7 | neiztērētā budžeta daļa |
| S4 | torņa efektivitāte 25. vilnī (priekšaprēķins) | S8 | torņu pāru sinerģija (priekšaprēķināta pāru tabula) |

- **Svari UI:** *Kalibrētie svari (D6 regresija)* (noklusējums) vai *Vienādi svari (S1–S8)*. Kalibrētie: S1 14, S2 7, S3 16,
  S4 22, S5 21, S6 0, S7 0, S8 20. Kalibrētie svari ir pāru ranžēšanas regresijas koeficienti, kas prognozē kaujas
  iznākumu.
- **Algoritmi:** FIRST_FIT konstrukcija + Late Acceptance / Hill Climbing / Tabu Search / Simulated Annealing.
  Noklusējums *Automātiski*: Tabu Search kartēm līdz 400 šūnām (20×20), lielākām Simulated Annealing (pēc D2).
  Gājieni: maiņa, dubultā maiņa un SynergyMove (apmaiņa nav vajadzīga: sloti ir savstarpēji aizvietojami, tāpēc
  divu slotu apmaiņa dod to pašu izvietojumu).

## Savas kartes

Panelī *Iestatījumi* ir poga **📂 Ielādēt scenāriju (JSON)**. Serveris failu pārbauda, ielādētā karte parādās
scenāriju sarakstā (📄), un to var optimizēt, novērtēt, simulēt un atskaņot tāpat kā iebūvētās. Ja failā ir kļūdas
(piemēram, maršrutā ir pārrāvums), to saraksts parādās zem iestatījumiem. Formāts ir tāds pats kā iebūvētajiem
scenārijiem; piemērs ir [`datasets/examples/zigzag-10x8.json`](datasets/examples/zigzag-10x8.json):

```json
{ "schemaVersion": 2, "id": "mana-karte", "name": "…", "rules": "r1-0.2", "budget": 300, "maxTowers": 4,
  "map": { "width": 10, "height": 8, "obstacles": [{"x": 4, "y": 3}],
           "routes": [{ "id": "main", "cells": [{"x": 0, "y": 1}, {"x": 1, "y": 1}, …] }] } }
```

Maršruta šūnas ir secīgas kaimiņšūnas, un maršruts beidzas bāzē; maršrutu var būt vairāki. Būvējamās šūnas nav
jānorāda: tās ir visas šūnas, kas nav ceļš un nav šķērslis. Tāpat var ielādēt jebkuru benchmark instanci no
`datasets/d1/` un `datasets/d6/` (XS–XL, arī neredzēto test2 kopu).

## Testa piemēri caur UI

Pārbaudīts 2026-12-29 caur to pašu REST API, ko izmanto UI. Visur, kur nav norādīts citādi, budžets un torņu skaits
paliek scenārija noklusējuma vērtībās. Visi torņu tipi ir atzīmēti, max ir tukšs. Ar laika limitu darbināta risināšana
uz lēnāka datora var dot nedaudz citu score; XS piemēros rezultāts ir precīzais optimums, tāpēc tam jāsakrīt.

| # | Iestatījumi (panelis *Iestatījumi*) | Darbības | Sagaidāmais rezultāts |
|---|---|---|---|
| T1 | `xs-8x8`, Vienādi svari, Tabu Search, laiks 10 s | *Optimizēt*, tad *Simulēt kauju* | `0hard/650143soft` (precīzais optimums: pilnā pārlasē 12 037 765 derīgi izkārtojumi), 2 Cannon + 2 Archer, cena 300; kauja 40/50 viļņi |
| T2 | kā T1, bet *Kalibrētie svari* | *Optimizēt*, *Simulēt kauju* | `0hard/663593soft` (arī precīzais optimums), 2 Cannon + 2 Archer; kauja 39/50 — augstāks score, bet par 1 vilni mazāk |
| T3 | `v09-two-routes-merge` (divi maršruti), Kalibrētie svari, Tabu Search, 10 s | *Optimizēt*, *Simulēt kauju* | `0hard/738587soft`, 2 Cannon + 2 Archer; kauja 24/50 |
| T4 | kā T3, bet Cannon **neatzīmēts**, Archer max = 2 (H4) | *Optimizēt*, *Simulēt kauju* | derīgs, `0hard/640898soft`, 2 Archer + 2 Magic, cena 280; Cannon nav; kauja 23/50 |
| T5 | `v07-s-12x12`, budžets 300, torņu skaits 4, Kalibrētie svari, Tabu Search, 15 s | *Optimizēt*, *Simulēt kauju* | derīgs, `0hard/628515soft`, 2 Cannon + 2 Archer; kauja 45/50 |
| T6 | pēc T1, panelis *Manuāla izvietošana* (vajag licenci) | *Ņemt optimizētāja risinājumu* → *Novērtēt* | tas pats `0hard/650143soft` |
| T7 | turpinājums T6 (vajag licenci) | uzklikšķini uz viena Archer torņa (klikšķis maina tipu Archer → Cannon → Magic → Ice → tukšs) → *Novērtēt* | statusā „pārsniegts ierobežojums”, cena 350 / 300; score `-50hard/…`, ierobežojums „Budget overflow” |
| T8 | rezultāts pēc T1 | sadaļā *Kaujas atskaņošana* vilnis 25 → *Atskaņot vilni*; pamēģini pauzi, ātrumu un slīdni | ienaidnieki (goblins, skrējējs, bruņinieks, ogrs) iet pa maršrutu, torņi pagriežas un šauj (bultas, lādiņi ar sprādzienu, zibens, sals), vilnis 25 pilnībā atvairīts; animācijas var izslēgt ar izvēles rūtiņu *animācijas*. *Atskaņot visu kauju* rāda viļņus pēc kārtas ar uzkrātu bāzes HP (HUD „vilnis N / 50”, *Pāriet uz* vilni, ātrums līdz 64×); beigās viļņu skaits sakrīt ar kaujas rezultātu |
| T9 | `v08-m-20x20`, Vienādi svari, laiks 120 s | *Optimizēt*, pēc dažām sekundēm *Apturēt* | darba fāze `STOPPED`, labākais atrastais risinājums paliek redzams |
| T10 | *Ielādēt scenāriju (JSON)* → `datasets/examples/zigzag-10x8.json`, Tabu Search, 10 s | *Optimizēt*, *Simulēt kauju* | sarakstā „📄 example-zigzag-10x8 — 10×8, 1 maršr., 51 šūnas”; derīgs risinājums, kauja ≈ 39/50 |
| T11 | ielādē `datasets/d6/d1-xl-s15.json` (neredzētā test2, XL 32×32) | *Optimizēt* (30 s), *Simulēt kauju* | karte 32×32 ar 3 maršrutiem; derīgs (`0hard/…`), ap 10 torņiem; kauja 50/50 |

Score skaidrojums: pēc optimizācijas atver *Optimizācijas dati (Timefold)*. Tur ir score sadalījums pa kritērijiem,
kritēriju tabula ar svariem un robežām U, torņi, maršruti un S8 pāri; *Timefold detaļas* rāda ierobežojumu analīzi.

## Testi

```bash
cd backend && ./mvnw test        # 305 testi (JUnit 5; Timefold ConstraintVerifier, simulators, REST, benchmark rīki)
cd frontend && npm test          # Vitest, 48 testi
```

Kā soli pa solim atkārtot visus testus, Docker pārbaudi un benchmark rezultātus: [`ATKARTOSANA.md`](ATKARTOSANA.md).

## Benchmarki

Visas komandas ir [`benchmarks/README.md`](benchmarks/README.md), rezultāti un statistika [`benchmarks/RESULTS.md`](benchmarks/RESULTS.md).
Instances ir XS–XL, katrai 5 sēklas. Galvenais salīdzinājums ir pie vienāda novērtēto gājienu skaita, tāpēc tas ir
reproducējams neatkarīgi no datora; vienāda laika eksperiments ir atsevišķs.

- Tabu Search ir labākais algoritms XS–M kartēm (XS instancēs tas sasniedz precīzo optimumu, pārbaudīts ar pilnu
  pārlasi), Simulated Annealing — L–XL kartēm.
- Kalibrētie svari neredzētajā test2 kopā (25 kartes × 5 sēklas) dod vidēji 43,67 viļņus pret 42,89 ar vienādiem
  svariem (+0,78 viļņa). Pēc mērķa y = viļņi + bāzes HP/101, vidēji pa kartēm, starpība ir Δy = +0,98
  (95 % CI −0,44…+2,32), Wilcoxon p = 0,028, pēc Holm korekcijas 0,17. Ieguvums ir neliels un tikai robežās nozīmīgs.
- SynergyMove un NearbyMove pie vienāda gājienu budžeta uzlabojumu nedod. Dubultā maiņa ir būtiska: bez tās vidēji
  −1,14 viļņi.
- Visi ar gājienu limitu kontrolētie rezultāti un kalibrācija ar gala kodu atkārtojas bit-precīzi
  ([`RESULTS.md` §6](benchmarks/RESULTS.md)).

## REST API

| Metode | Ceļš | Nozīme |
|---|---|---|
| GET | `/api/scenarios`, `/api/scenarios/{id}`, `/api/algorithms`, `/api/weights` | katalogs |
| GET | `/api/info` | vai pieejama score analīze (Timefold Enterprise licence) |
| POST | `/api/scenarios/validate` | pārbauda lietotāja scenāriju; atgriež to ar aprēķinātām šūnām vai 400 ar kļūdām |
| POST | `/api/jobs` | asinhrona risināšana (`SolverManager`); atgriež `jobId` |
| GET | `/api/jobs/{id}`, `/api/jobs/{id}/solution`, `/api/jobs/{id}/analysis` | statuss, labākais risinājums, score analīze |
| POST | `/api/jobs/{id}/stop` | apturēšana |
| POST | `/api/evaluate` | izvietojuma score un skaidrojums (arī nederīgam) |
| POST | `/api/simulate` | neatkarīga kauja (1.–50. vilnis vai viens vilnis; `events: true` — atskaņošanas dati) |

Piemērs: `curl -X POST localhost:8081/api/jobs -H 'Content-Type: application/json' -d '{"scenarioId":"xs-8x8","algorithm":"TABU_SEARCH","spentLimitSeconds":10}'`
