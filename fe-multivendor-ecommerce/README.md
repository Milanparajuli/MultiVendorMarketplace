# Marketplace frontend

One Next.js app for every site of the platform. Which site a request is for comes from its host:

| Host | Site |
|---|---|
| `admin.<root>` | Platform console (super-admin): marketplaces, plans, background jobs |
| `<slug>.<root>` | A marketplace: storefront, account, `/admin` for its staff, `/seller` for its stores |
| any other host | A marketplace on its own custom domain (verified in the console) |
| `<root>` | Welcome page, with the way into the console |

`<root>` is `NEXT_PUBLIC_ROOT_DOMAIN`.

## Running it

The backend (`server/`, gateway on port 8088) must be running. Then:

```bash
cp .env.example .env     # then adjust if needed
npm install
npm run dev
```

| Variable | Meaning |
|---|---|
| `API_BASE_URL` | The gateway, as this app's server reaches it (`http://localhost:8088`). Never sent to the browser. |
| `NEXT_PUBLIC_ROOT_DOMAIN` | The domain every site hangs off, with the port in development (`localhost:3000`). |
| `NEXT_PUBLIC_SITE_PROTOCOL` | `http` in development, `https` in production. |

Browsers resolve `*.localhost` to your machine, so no hosts file is needed:

- `http://admin.localhost:3000`: sign in with the platform administrator (the backend's `BOOTSTRAP_ADMIN_*`).
- Create a marketplace there, e.g. `himalbazaar`, then open `http://himalbazaar.localhost:3000`.
- `http://localhost:3000`: the welcome page.

If port 3000 is taken, run on another and keep the root domain in step:
`NEXT_PUBLIC_ROOT_DOMAIN=localhost:3100 npx next dev -p 3100`.

## How it talks to the API

The browser only ever calls this app, at `/api/gw/*` on the site it is on (same origin, so no CORS on any host).
`src/app/api/gw/[...path]/route.ts` forwards to the gateway's `/api/v1/*` and adds:

- `X-Tenant` from the host (`platform` on the console), or `X-Forwarded-Host` on a custom domain;
- `Authorization` from the httpOnly `mvm_at` cookie, refreshed with `mvm_rt` when it expires (once per rotation,
  so concurrent requests do not trip refresh-token reuse detection);
- `X-Device-Id` from `mvm_did`, and the client's address.

Tokens never reach JavaScript: sign-in and sign-up answers are returned without them. `src/proxy.ts` keeps each
site to its own pages and sends signed-out visitors of private pages to `/login`.

## Code layout

Follows `agents/AGENTS.md`: features live under `src/app/(public)` and `src/app/(private)`, each with its own
`_components`, `_service` (`*.api.ts` endpoint descriptors, `*.query.ts` react-query hooks), `_schema` (zod) and
`_constants`. Shared pieces are in `src/components` (`ui` from shadcn, `shared`, `layout`, `bento`) and `src/lib`.

```bash
npx eslint src        # lint
npx tsc --noEmit      # types (run `npx next typegen` first after adding routes)
```
