# Frontend (Vue 3 + Vite + TypeScript)

Web client of the Tower Defense placement optimizer: choose a scenario, budget, tower count, per-type targeting,
weight profile, local search algorithm and time limits; start/stop a solver job (polling), read the score breakdown
and run an independent battle simulation of the best layout.

```bash
npm install
npm run dev        # http://localhost:5173, /api is proxied to the backend (default http://localhost:8080)
BACKEND_URL=http://localhost:8081 npm run dev   # backend on another port
npm test           # unit/component tests (Vitest + Vue Test Utils)
npm run build      # type check + production build into dist/
```

The backend must be running (`cd ../backend && ./mvnw spring-boot:run`).
