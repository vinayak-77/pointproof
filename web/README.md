# PointProof web

Next.js 16 app. In F2 it holds only the card knowledge admin at `/admin`: the review queue, a draft's rules next to
the bank's own text, golden examples, and failed jobs. Design follows the `pointproof-ui` skill (Ledger tokens in
`src/styles/tokens.css`).

```bash
npm ci
cp ../.env.example .env.local   # needs CORE_API_URL, ADMIN_API_TOKEN, ADMIN_UI_USER, ADMIN_UI_PASSWORD
npm run dev                     # http://localhost:3000/admin, asks for ADMIN_UI_USER / ADMIN_UI_PASSWORD

npm run lint && npm run typecheck && npm test   # unit tests (Vitest)
npm run build && npm run e2e                    # browser smoke test against a mocked core-api (e2e/mock-core.mjs)
```

- The admin token stays on the server: pages and server actions call core-api from Node, never from the browser.
- `src/proxy.ts` (Next 16's name for middleware) puts HTTP Basic auth on `/admin`.
- `e2e/screenshots.mjs` takes the review-gate screenshots (360 and 1280 wide, light and dark) into `docs/screenshots/`.
