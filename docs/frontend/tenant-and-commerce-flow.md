# Frontend guide: from the super-admin to a working marketplace

This guide covers everything the frontend calls, in the order it happens:

1. The platform owner (super-admin) defines plans.
2. They create a marketplace (a *tenant*) and configure it.
3. The marketplace's own administrator sets it up.
4. Vendors join and list products.
5. Customers browse, order and pay.

Every endpoint below goes through the gateway and is documented in Swagger: **http://localhost:8088/docs**. Pick
the service from the drop-down at the top right.

Two companions:
- [`README.md` → Frontend integration](../../README.md#frontend-integration): every header, tokens,
  paging, data formats and error handling;
- [`api-reference.md`](api-reference.md): each endpoint's exact contract (who may call it, headers, parameters,
  body fields with their rules and an example, response fields, error codes).

---

## 1. Basics every screen needs

### 1.1 Base URL and the marketplace header

All calls go to the gateway: `http://localhost:8088` locally (later the ngrok or production host). Each call
must say which marketplace it is for:

| Who | How the gateway knows the marketplace |
|---|---|
| Super-admin console | Header `X-Tenant: platform` |
| A marketplace's storefront or admin | Header `X-Tenant: <marketplace id>`. The Next.js server takes the slug from the address and asks `GET /api/v1/tenant/by-slug/{slug}` for the id |
| A marketplace on its own domain | Nothing extra: the gateway recognises a **verified** custom domain from the `Host` |

The gateway turns this into the internal `X-Tenant-Id`. Anything the client sends as `X-Tenant-Id` is
discarded, so never try to set it.

### 1.2 Tokens

- Sign in with `POST /api/v1/auth/login`, body `{ "email", "password" }`. The response `data` contains:
  - `accessToken`, valid 15 minutes; send it as `Authorization: Bearer <token>`;
  - `refreshToken`, valid 7 days and rotated on every use;
  - `user`, with id, name and `roles`.
- Refresh with `POST /api/v1/auth/refresh` before the access token expires. Each refresh token works once:
  store the new one every time. Reusing an old one signs the whole session out (theft protection).
- Sign out with `POST /api/v1/auth/logout`.
- **A token belongs to one marketplace.**
  - Using it with another marketplace's `X-Tenant` returns 403 `TENANT_MISMATCH`.
  - The super-admin's token is valid only with `X-Tenant: platform`.
- **Roles live in the token** (`CUSTOMER`, `VENDOR_OWNER`, `VENDOR_STAFF`, `MODERATOR`, `FINANCE`, `ADMIN`,
  `SUPER_ADMIN`). After a role changes (e.g. a vendor application is approved), call refresh so the new token
  carries it.
- Optional device headers on login and refresh: `X-Device-Id` (random, generated once per install),
  `X-Device-Name`, `X-Client-Platform` (`web` / `android` / `ios`), `X-App-Version`.

### 1.3 One response shape for everything

```json
{ "status": true, "code": "OK", "message": "Order placed.", "data": { ... },
  "errors": null, "timestamp": "2026-12-09T10:00:00Z", "traceId": "5d61f605-..." }
```

- `status: false` on any error.
- `code` is a stable machine code to switch on, e.g. `FEATURE_NOT_IN_PLAN` or `PRICE_CHANGED`.
- `message` is safe to show to the user as is.
- `errors` holds per-field problems for validation errors (400 `VALIDATION_FAILED`):
  `[{ "field": "phone", "message": "must be a valid phone number" }]`.
- `traceId` is worth showing in error dialogs ("quote this when contacting support").

### 1.4 Idempotency-Key (no double charges)

Actions that move money or create something important require an `Idempotency-Key` header with a new random
UUID per user action:
- starting a payment;
- reporting a bank or QR payment;
- recording a payment or a refund.

**Reuse the same key only when retrying the same request** (a timeout, a double click). The retry returns the
first answer with `Idempotent-Replayed: true`. Reusing a key with a different body returns 422
`IDEMPOTENCY_KEY_REUSED`.

Placing an order works the same way, but through a `checkoutId` in the body instead of the header.

---

## 2. Super-admin console (`X-Tenant: platform`)

The first super-admin account comes from the server's environment (`BOOTSTRAP_ADMIN_EMAIL` /
`BOOTSTRAP_ADMIN_PASSWORD`). Every endpoint in this section needs `SUPER_ADMIN` **and** `X-Tenant: platform`.

### 2.1 Sign in

```http
POST /api/v1/auth/login
X-Tenant: platform

{ "email": "owner@platform.com", "password": "…" }
```

### 2.2 Read what can be configured (build the forms from it)

```http
GET /api/v1/platform/catalogue
```

The response has three lists. Use them to build the plan and override forms instead of hard-coding them:

- **features**, switches with a description and an optional parent (a child only works while its parent is on):

  | Feature | Meaning |
  |---|---|
  | `PAYMENTS` | Online payments in general. Off = cash on delivery only |
  | `PAYMENT_ESEWA` | Customers can pay with eSewa (needs `PAYMENTS`) |
  | `PAYMENT_KHALTI` | Customers can pay with Khalti (needs `PAYMENTS`) |
  | `PAYMENT_FONEPAY` | Customers can pay by QR (needs `PAYMENTS`) |
  | `PAYMENT_BANK_TRANSFER` | Customers can pay by bank transfer (needs `PAYMENTS`) |
  | `CASH_ON_DELIVERY` | Customers can pay the courier |
  | `COUPONS` | Marketplace coupons at checkout |
  | `MULTI_VENDOR` | Outside businesses can apply to sell |
  | `VENDOR_STAFF` | Stores can add team members |
  | `DEVICE_MANAGEMENT` | Users see and sign out their devices |
  | `CUSTOM_DOMAIN` | The marketplace can use its own domain |

- **quotas**, numeric limits: `MAX_VENDORS`, `MAX_PRODUCTS`, `ORDERS_PER_MONTH`. A missing limit means unlimited.
- **settings**, business rules with a type, default, min and max. The server refuses values outside the bounds:

  | Setting | Type | Default | Bounds | What it does |
  |---|---|---|---|---|
  | `TIME_ZONE` | zone | Asia/Kathmandu | — | When daily jobs run |
  | `ORDER_PAYMENT_WINDOW` | duration | PT24H | PT15M – P6D | Time to pay a prepaid order before it is cancelled |
  | `ORDER_ACCEPTANCE_WINDOW` | duration | PT24H | PT1H – P7D | Time a store has to accept its part |
  | `ORDER_RESERVATION_GRACE` | duration | PT1H | PT0S – PT24H | Extra stock hold after the payment deadline |
  | `ORDER_VERIFICATION_WINDOW` | duration | PT48H | PT1H – P3D | How long an order waits after a bank or QR payment is reported |
  | `ORDER_DELIVERY_CHARGE` | money | 500 | 0 – 100000 | Delivery charge per order (Rs) |
  | `PAYMENT_REVIEW_AFTER` | duration | PT72H | PT1H – P30D | When an unconfirmed online payment goes to finance |
  | `COMMISSION_MIN_BPS` | integer | 0 | 0 – 5000 | Lowest commission the marketplace may charge (basis points, 100 = 1%) |
  | `COMMISSION_MAX_BPS` | integer | 5000 | 0 – 5000 | Highest commission it may charge |

  Durations are ISO-8601: `PT30M` is 30 minutes, `PT24H` is 24 hours, `P3D` is 3 days.

### 2.3 Plans

```http
GET  /api/v1/platform/plans
POST /api/v1/platform/plans
PUT  /api/v1/platform/plans/{planId}
```

```json
{
  "code": "growth",
  "name": "Growth",
  "description": "For marketplaces with up to 50 stores",
  "monthlyPrice": 4999.00,
  "active": true,
  "features": ["PAYMENTS", "PAYMENT_ESEWA", "PAYMENT_KHALTI", "CASH_ON_DELIVERY", "COUPONS", "MULTI_VENDOR"],
  "limits": { "MAX_VENDORS": 50, "MAX_PRODUCTS": 5000, "ORDERS_PER_MONTH": 20000 },
  "settings": { "ORDER_PAYMENT_WINDOW": "PT12H", "ORDER_DELIVERY_CHARGE": "150" }
}
```

Settings not listed take their default. Changing a plan changes every marketplace on it within seconds.

### 2.4 Create a marketplace

```http
POST /api/v1/platform/tenants
```

```json
{
  "slug": "himalbazaar",
  "planCode": "growth",
  "profile": {
    "name": "Himal Bazaar",
    "legalName": "Himal Bazaar Pvt. Ltd.",
    "contactEmail": "hello@himalbazaar.com",
    "contactPhone": "+9779812345678"
  },
  "admin": {
    "email": "admin@himalbazaar.com",
    "fullName": "Sita Sharma",
    "phone": "+9779811111111",
    "password": "a-strong-password-1"
  }
}
```

- `slug` is 3 to 40 lower-case letters, digits or `-`, and cannot change later. It is what the storefront sends
  in `X-Tenant`.
- `admin` becomes the marketplace's first **ADMIN**. The password is stored only as a hash; hand it over
  securely.
- The marketplace starts as **`PROVISIONING`**: every service prepares its data. It becomes **`ACTIVE`** by
  itself within seconds.
- **Show progress** by polling `GET /api/v1/platform/tenants/{id}` until `status` is `ACTIVE`. The response's
  `readyServices` and `pendingServices` say which services are done.
- Until then, calls to that marketplace answer 409 `TENANT_NOT_READY`.

### 2.5 Configure one marketplace

All of these need a `reason` (shown in the history). Most take an optional `expiresAt`, after which the plan
decides again: useful for trials ("Khalti free for 30 days").

| Goal | Call |
|---|---|
| List or search marketplaces | `GET /api/v1/platform/tenants?status=&planCode=&q=&page=&size=&sort=createdAt,desc` |
| Details (plan, effective entitlements, overrides, domains, set-up progress) | `GET /api/v1/platform/tenants/{id}` |
| Edit name and contacts | `PUT /api/v1/platform/tenants/{id}/profile` |
| Move to another plan | `POST /api/v1/platform/tenants/{id}/plan` `{ "planCode", "reason" }` |
| Turn a feature on/off just for them | `PUT /api/v1/platform/tenants/{id}/features/{FEATURE}` `{ "enabled": true, "expiresAt": null, "reason" }` |
| Back to the plan's feature | `DELETE /api/v1/platform/tenants/{id}/features/{FEATURE}` |
| Different limit | `PUT /api/v1/platform/tenants/{id}/limits/{QUOTA}` `{ "limit": 200, "reason" }` (`null` = unlimited) |
| Back to the plan's limit | `DELETE /api/v1/platform/tenants/{id}/limits/{QUOTA}` |
| Different business rule | `PUT /api/v1/platform/tenants/{id}/settings/{SETTING}` `{ "value": "PT6H", "reason" }` |
| Commission range the marketplace may charge | the settings `COMMISSION_MIN_BPS` and `COMMISSION_MAX_BPS` (basis points, 100 = 1%; default 0 to 5000) |
| Back to the plan's rule | `DELETE /api/v1/platform/tenants/{id}/settings/{SETTING}` |
| Custom domain | `POST /api/v1/platform/tenants/{id}/domains` `{ "host": "shop.example.com" }`; the response holds a `verificationToken` to publish as DNS TXT record `_mvm-verify.shop.example.com`; then `POST …/domains/{host}/verify` |
| Remove a domain | `DELETE /api/v1/platform/tenants/{id}/domains/{host}` |

`entitlements` in the details response is the **effective** result (plan plus overrides); show that, not the
plan.

### 2.6 Lifecycle (billing, abuse, closing)

Each of these takes `{ "reason": "…" }`.

| Call | Status | What customers and staff see |
|---|---|---|
| `POST …/{id}/overdue` | `OVERDUE` | Everything readable; any change answers 403 `TENANT_READ_ONLY` |
| `POST …/{id}/suspend` | `SUSPENDED` | Every call answers 403 `TENANT_SUSPENDED` |
| `POST …/{id}/reinstate` | `ACTIVE` | Back to normal |
| `POST …/{id}/terminate` | `TERMINATED` | Closed for good (403 `TENANT_SUSPENDED`) |

Background work that protects customers continues while a marketplace is suspended: payment checks and
releasing held stock.

### 2.7 Background jobs per marketplace

Jobs (payment and acceptance deadlines, releasing held stock, payment reconciliation, cleanup) run by
themselves. The super-admin can tune them per marketplace:

| Goal | Call |
|---|---|
| All jobs, their default schedule, how many marketplaces each keeps failing for | `GET /api/v1/platform/jobs` |
| One marketplace's jobs (schedule, next run, last outcome, `failing`) | `GET /api/v1/platform/tenants/{id}/jobs` |
| Own schedule for one marketplace | `PUT …/tenants/{id}/jobs/{jobKey}/schedule` `{ "every": "PT5M", "reason" }` or `{ "cron": "0 30 3 * * *", "reason" }` (cron in the marketplace's time zone); 422 `SCHEDULE_TOO_FREQUENT` below the job's minimum |
| Back to the default schedule | `DELETE …/tenants/{id}/jobs/{jobKey}/schedule` |
| Pause for one marketplace (optionally until a time) | `PUT …/tenants/{id}/jobs/{jobKey}/pause` `{ "reason", "until": null }` |
| Resume | `DELETE …/tenants/{id}/jobs/{jobKey}/pause` |
| Run now | `POST …/tenants/{id}/jobs/{jobKey}/runs` (409 `JOB_PAUSED` while paused) |
| Pause a job for every marketplace | `PUT /api/v1/platform/jobs/{jobKey}/pause` |
| History (30 days), filterable | `GET /api/v1/platform/job-runs?tenantId=&jobKey=&status=&cursor=` |

A run that is not allowed (feature off, marketplace suspended, already running) is **SKIPPED** with a reason;
it is not an error. Show `failing: true` prominently: the job failed three times in a row.

---

## 3. Every marketplace frontend: load the marketplace first

The storefront, the marketplace admin and the vendor dashboard all start with:

```http
GET /api/v1/tenant
X-Tenant: <marketplace id>
```

```json
{ "id": "…", "slug": "himalbazaar", "name": "Himal Bazaar", "status": "ACTIVE",
  "features": ["PAYMENTS", "PAYMENT_ESEWA", "CASH_ON_DELIVERY", "COUPONS", "MULTI_VENDOR"],
  "limits": { "MAX_PRODUCTS": 5000 } }
```

- **Hide what the plan does not include.** Examples:
  - no coupon box without `COUPONS`;
  - no "Become a seller" link without `MULTI_VENDOR`;
  - only the payment methods that are in `features`.
- If the UI misses one, the API still answers 403 `FEATURE_NOT_IN_PLAN` with a message you can show.
- Handle the status:
  - 409 `TENANT_NOT_READY`: "being set up", retry shortly;
  - 403 `TENANT_SUSPENDED`: a "temporarily unavailable" page;
  - 403 `TENANT_READ_ONLY`: browsing works, hide or disable buttons that change anything;
  - 404 `TENANT_NOT_FOUND`: unknown id, slug or domain.
- This endpoint needs no sign-in. Cache it for a minute or so.

---

## 4. Marketplace administrator (`X-Tenant: <marketplace id>`, role `ADMIN`)

The first admin signs in with the email and password from section 2.4, at their own marketplace.

### 4.1 Staff

| Goal | Call |
|---|---|
| Users, search, details | `GET /api/v1/admin/users`, `GET /api/v1/admin/users/{id}` |
| Create a staff account | `POST /api/v1/admin/users` |
| Change roles (`MODERATOR`, `FINANCE`, `ADMIN`) | `PUT /api/v1/admin/users/{id}/roles` |
| Block or unblock | `PATCH /api/v1/admin/users/{id}/status` |

Admins cannot change their own roles or status.

### 4.2 Getting paid

| Goal | Call |
|---|---|
| eSewa or Khalti merchant keys (the marketplace's own merchant account) | `PUT /api/v1/admin/payments/providers/{ESEWA,KHALTI}` `{ "environment": "TEST" or "LIVE", "merchantCode" (eSewa), "secretKey" }`; afterwards only the last four characters are shown |
| Bank account shown to customers | `PUT /api/v1/admin/payments/instructions/BANK_TRANSFER` `{ "accountName", "bankName", "accountNumber", "branch", "note" }` |
| QR shown to customers | `PUT /api/v1/admin/payments/instructions/QR` `{ "accountName", "qrImageUrl": "https://…", "note" }` |
| Stop offering a method | `DELETE …/providers/{p}` or `DELETE …/instructions/{method}` |

A method appears to customers only when **both** the plan includes it and it is set up here.

### 4.3 Catalogue rules, vendors, coupons

| Goal | Call |
|---|---|
| Categories | `GET/POST /api/v1/admin/catalog/categories`, `PUT …/categories/{id}` |
| Words not allowed in products | `GET/POST /api/v1/admin/catalog/prohibited-terms`, `DELETE …/{termId}` |
| Products waiting for approval (`MODERATOR` or `ADMIN`) | `GET /api/v1/admin/catalog/products?status=PENDING_APPROVAL`, then `POST …/{id}/approve`, `POST …/{id}/reject`, or `POST …/{id}/remove` |
| Vendor applications (`MODERATOR` or `ADMIN`) | `GET /api/v1/admin/vendors`, `POST /api/v1/admin/vendors/{id}/review` (approve, reject or ask for changes); also `suspend`, `reinstate`, `terminate` |
| Vendor payout accounts (`FINANCE`) | `GET …/vendors/{id}/payout-accounts`; `verify`, `reject`; `reveal` shows the full number and is audited |
| Coupons (needs `COUPONS`) | `GET/POST /api/v1/admin/coupons`, `PUT …/{couponId}` |
| Commission rules (`ADMIN`; `FINANCE` reads) | `GET /api/v1/admin/catalog/commission-rules?vendorId=&categoryId=&state=ACTIVE\|UPCOMING\|ENDED`, `POST` to add, `POST …/{ruleId}/end`; `GET …/commission-rules/range` for the rate field's limits |

**Commission.** Each category has its own rate. Rules override it for a store, a category, a store in one category,
or the whole marketplace (leave `vendorId` and/or `categoryId` out), from `startsAt` (empty = now) until `endsAt`
(empty = until ended):

```json
POST /api/v1/admin/catalog/commission-rules
{ "vendorId": "…", "categoryId": "…", "rateBps": 600, "startsAt": "2026-10-01T00:00:00Z", "endsAt": "2026-10-20T00:00:00Z", "note": "Dashain offer" }
```

At checkout the most specific rule in force wins (store and category → store → category → marketplace → the
category's rate), and the order keeps that rate. Rates outside the platform's range are refused (422
`COMMISSION_OUT_OF_BOUNDS`, whose message names the range); two rules for exactly the same store and category may not
overlap (409 `COMMISSION_RULE_OVERLAPS`: end the old one first). Each rule in the list has `scope` and `state`.

### 4.4 Orders and money (`ADMIN`, `FINANCE`, `MODERATOR` as noted in Swagger)

| Goal | Call |
|---|---|
| All orders | `GET /api/v1/admin/orders`, `GET …/{orderId}` |
| Cancel | `POST /api/v1/admin/orders/{orderId}/cancel` |
| Delivery outcome of a store's part | `POST /api/v1/admin/orders/vendor-orders/{id}/delivery` (delivered with proof, or failed); also `…/reattempt` and `…/return-to-vendor` |
| Online payments to look at | `GET /api/v1/admin/payments?needsReview=true`; `POST …/{id}/recheck`; `POST …/{id}/reviewed` |
| Bank transfers, QR payments and cash waiting to be checked | `GET /api/v1/admin/payments/manual?status=SUBMITTED` |
| It arrived | `POST /api/v1/admin/payments/manual/{id}/verify` `{ "amount": "<what actually arrived>", "note" }` |
| It did not arrive | `POST /api/v1/admin/payments/manual/{id}/reject` `{ "reason" }` (the customer sees the reason) |
| Cash a courier handed over | `POST /api/v1/admin/payments/manual` (Idempotency-Key) with `"method": "CASH_ON_DELIVERY"`; `reference` = receipt number |
| Refund | `POST /api/v1/admin/payments/refunds` (Idempotency-Key) `{ "paymentId", "amount", "reason", "providerReference" }`; **another** person approves: `POST …/refunds/{id}/approve` or `reject` |

Two-person rules the UI should explain:
- The person who recorded a payment, or the customer who made it, cannot verify it (403 `VERIFY_SAME_PERSON`).
- The person who recorded a refund cannot approve it (403 `REFUND_SAME_PERSON`).

---

## 5. Vendor (seller) journey

Needs `MULTI_VENDOR` for outside sellers.

1. **Account.** Register as a customer: `POST /api/v1/auth/register` `{ "email", "phone", "fullName", "password" }`.
2. **Apply.**
   - Submit: `POST /api/v1/vendors` `{ "application": { "businessName", "ownerName", "contactEmail",
     "contactPhone", "businessAddress", "pickupAddress", "registrationNumber", "taxNumber", … },
     "agreementVersion": "…", "acceptAgreement": true }`.
   - See your stores: `GET /api/v1/vendors/mine`.
   - If asked for changes: edit with `PUT …/{vendorId}/application`, then `POST …/application/resubmit`.
3. **Approved.** An admin reviews it (section 4.3). Then **refresh the token** to receive `VENDOR_OWNER`.
4. **Store front.**
   - Edit the profile: `PATCH /api/v1/vendors/{vendorId}/store-profile`.
   - Team (needs `VENDOR_STAFF`): `GET/POST /api/v1/vendors/{vendorId}/members`, then per member
     `PUT …/members/{memberId}/permissions` or `DELETE …/members/{memberId}`.
   - Payout account: `POST /api/v1/vendors/{vendorId}/payout-accounts`.
5. **Products** (`MAX_PRODUCTS` applies), under `/api/v1/catalog/vendors/{vendorId}/products`:
   - create a draft (`POST`) and edit it (`PUT /{id}`);
   - variants: `POST /{id}/variants`, `PUT /{id}/variants/{variantId}`;
   - submit for approval: `POST /{id}/submit`;
   - after approval, hide or show it: `POST /{id}/hide`, `POST /{id}/show`.
   - what the store pays per category now, and which rule decided it:
     `GET /api/v1/catalog/vendors/{vendorId}/commission-rates` → `[{ categoryId, categoryPath, rateBps, source, until }]`.
6. **Stock**, under `/api/v1/inventory/vendors/{vendorId}/items`:
   - restock or adjust: `POST /{variantId}/movements`;
   - history: `GET /{variantId}/movements`;
   - low-stock alert level: `PUT /{variantId}/threshold`.
7. **Sales**, under `/api/v1/sales/vendors/{vendorId}/orders`:
   - list incoming orders: `GET`;
   - `POST /{id}/accept` before `ORDER_ACCEPTANCE_WINDOW` runs out, or it is cancelled automatically;
   - `POST /{id}/reject`;
   - `POST /{id}/dispatch`, possible only once a prepaid order is fully paid. Cash on delivery can be
     dispatched right after accepting.

---

## 6. Customer journey (the storefront)

### 6.1 Browse (no sign-in needed)

| What | Call |
|---|---|
| Categories | `GET /api/v1/categories` |
| Products, search and filters | `GET /api/v1/products?q=&categoryId=&…` |
| One product | `GET /api/v1/products/{slug}` |
| Stores | `GET /api/v1/stores`, `GET /api/v1/stores/{slug}` |

### 6.2 Account

- Register with `POST /api/v1/auth/register`, then sign in (section 1.2). Accounts belong to **this
  marketplace only**: the same email at another marketplace is a different account.
- Profile: `GET/PATCH /api/v1/users/me`, password: `POST /api/v1/users/me/password`.
- **Email verification.** Registration emails a 6-digit code (valid 10 minutes) and the user shows
  `emailVerified: false`. Confirm with `POST /api/v1/auth/email-verification/confirm` `{ "code" }` (signed in);
  "Send again" is `POST /api/v1/auth/email-verification/send`, whose `data.resendAfter` says when the button may be
  enabled again (one a minute, five an hour; too soon is 429 `CODE_RECENTLY_SENT` or `CODE_SEND_LIMIT`).
- **Forgotten password** (no sign-in):
  1. `POST /api/v1/auth/password/forgot` `{ "email" }`. The answer is always the same, whether or not the
     address has an account: show its `message` and move to the code screen.
  2. `POST /api/v1/auth/password/reset` `{ "email", "code", "newPassword" }`. Every device is signed out, so send
     the user to sign-in. Errors: 422 `CODE_INVALID` (wrong, expired or unknown email) and 422
     `CODE_ATTEMPTS_EXCEEDED` (five wrong tries: request a new code).
  A reset also counts as confirming the email address.
- Devices (needs `DEVICE_MANAGEMENT`): `GET /api/v1/devices`, sign one out with `POST /api/v1/devices/{id}/sign-out`.
- Addresses: `GET/POST /api/v1/addresses`, `PUT/DELETE /api/v1/addresses/{id}`.

### 6.3 Cart and checkout

1. Cart:
   - see it: `GET /api/v1/cart`;
   - add: `POST /api/v1/cart/items` `{ "variantId", "quantity" }`;
   - change: `PUT /api/v1/cart/items/{variantId}`;
   - remove: `DELETE /api/v1/cart/items/{variantId}`.
2. **Preview:** `POST /api/v1/checkout/preview` `{ "couponCode": null }`. It returns the totals per store,
   the coupon discount, the delivery charge (`ORDER_DELIVERY_CHARGE`) and the total payable. Show it.
3. **Place the order:**

   ```http
   POST /api/v1/orders
   { "checkoutId": "<new UUID per checkout attempt>", "addressId": "…", "couponCode": null,
     "paymentMethod": "ESEWA", "expectedTotal": 2650.00 }
   ```

   - **`paymentMethod`** is one of `ESEWA`, `KHALTI`, `BANK_TRANSFER`, `QR` or `CASH_ON_DELIVERY`. Offer only
     the methods in the marketplace's `features` (and, for online ones, those in `GET /api/v1/payments/methods`).
   - **`checkoutId`** guards against double orders. Generate it once when the customer presses "Place order"
     and reuse it on retries: the same order comes back.
   - **`expectedTotal`** is the total from the preview. If prices changed since, the answer is 409
     `PRICE_CHANGED`: show the new preview and ask again.
   - The order is split per store, the stock is held, and for prepaid methods `paymentDueAt` says when it is
     cancelled unless paid (`ORDER_PAYMENT_WINDOW`).

### 6.4 Pay

**eSewa or Khalti**

1. Check what is online now with `GET /api/v1/payments/methods`. A method with `available: false` has a
   provider that is not responding: offer the other one.
2. Start the payment:

   ```http
   POST /api/v1/payments
   Idempotency-Key: <new UUID>
   { "orderId": "…", "provider": "ESEWA", "returnUrl": "https://<storefront>/checkout/payment",
     "cancelUrl": "https://<storefront>/checkout/cancelled" }
   ```

   The response contains `redirect`:
   - for **eSewa**, an HTML form to auto-submit (`method`, `url`, `fields`);
   - for **Khalti**, a URL to open.

   The return URL must be one of the marketplace's storefront origins.
3. The provider sends the customer back to your `returnUrl`:
   - **eSewa** adds `?data=…`; post it to `POST /api/v1/payments/esewa/return` `{ "data": "…" }`;
   - **Khalti** adds `?pidx=…`; post it to `POST /api/v1/payments/khalti/return` `{ "pidx": "…" }`.
4. **Results:**
   - The answer is `PAID` only when the provider's own status API confirms it.
   - While `confirming` is true, poll `GET /api/v1/payments/{paymentId}` (every few seconds) or call
     `POST …/{paymentId}/verify`.
   - If the customer closes the tab, the payment is still confirmed in the background.
   - 409 `PAYMENT_IN_PROGRESS` means another payment for this order is still open: let it finish.

**Bank transfer or QR**

1. Show where to pay: `GET /api/v1/payments/manual/instructions` returns the bank account and/or the QR image.
   Ask the customer to put the **order number** in the transfer remarks.
2. After paying, the customer reports it:

   ```http
   POST /api/v1/payments/manual
   Idempotency-Key: <new UUID>
   { "orderId": "…", "method": "BANK_TRANSFER", "amount": 2650.00, "reference": "FT2634312345",
     "paidAt": "2026-12-09T09:40:00Z", "payerName": "Ram Thapa", "proofUrl": "https://…/receipt.png" }
   ```

3. **What happens next:**
   - The payment shows as **SUBMITTED** until staff check the statement. Only then is it counted.
   - Meanwhile the order and its stock **wait** (`ORDER_VERIFICATION_WINDOW`, 48 hours by default), so a
     transfer made just before the deadline does not lose the order.
   - Show the status with `GET /api/v1/payments/manual?orderId=…`: `SUBMITTED`, `VERIFIED`, or `REJECTED`
     with `decisionNote` explaining why.
4. **Errors to handle:**

   | Code | Meaning |
   |---|---|
   | 409 `PAYMENT_REFERENCE_TAKEN` | This reference was already reported |
   | 422 `TOO_MANY_PAYMENT_REPORTS` | 3 reports are already waiting for this order |
   | 409 `PAYMENT_DEADLINE_PASSED` | Too late, the order is gone |
   | 422 `WRONG_PAYMENT_METHOD` | The order was placed with another method |

**Cash on delivery**

Nothing to do online. The order has no payment deadline. Staff record the cash after delivery.

### 6.5 After ordering

| What | Call |
|---|---|
| My orders | `GET /api/v1/orders` |
| One order | `GET /api/v1/orders/{orderId}` (status per store, `paymentStatus`, `balanceDue`, `refundDue`, deadlines) |
| Cancel before dispatch | `POST /api/v1/orders/{orderId}/cancel` `{ "reason" }` |
| Cancel one store's part | `POST /api/v1/orders/{orderId}/vendor-orders/{vendorOrderId}/cancel` `{ "reason" }` |

`paymentStatus` is one of `UNPAID`, `PARTIALLY_PAID`, `PAID` or `OVERPAID`. `OVERPAID` comes with
`refundDue`, which finance returns.

### 6.6 Notifications (everyone: customers, store teams, staff)

Each order step, payment decision, product review, store decision, low-stock warning and password change becomes
an in-app notification for the people concerned, usually with an email too (and a push to phones once Firebase is
configured). Nobody is told about their own action. Store notifications go to the store members whose permission
covers it (orders to `MANAGE_ORDERS`, products to `MANAGE_PRODUCTS`, stock to `MANAGE_INVENTORY`).

| What | Call |
|---|---|
| Bell badge | `GET /api/v1/notifications/unread-count` → `{ "unread" }` (poll every 30-60 s, or on focus) |
| List | `GET /api/v1/notifications?unreadOnly=&cursor=&size=` (cursor paging, newest first) |
| Open one | `POST /api/v1/notifications/{id}/read`, then go to its `link` |
| Mark all read | `POST /api/v1/notifications/read-all` |

Each item has `kind`, `title`, `body`, `link` (a path in this marketplace's frontend, such as
`/account/orders/{orderId}` or `/seller/{vendorId}/orders/{vendorOrderId}`), `createdAt` and `readAt`. Emails
link to the same paths, so the frontend needs those routes. Phones register their push token with
`PUT /api/v1/devices/current/push-token` `{ "token" }` with the same `X-Device-Id` header they signed in with
(works on every plan; 404 `DEVICE_NOT_FOUND` if that device never signed in), and remove it with `DELETE` on the same
path when signing out.

Locally every email lands in Mailpit at http://localhost:8025.

---

## 7. The whole flow at a glance

```mermaid
sequenceDiagram
    autonumber
    actor SA as Super-admin
    actor AD as Marketplace admin
    actor V as Vendor
    actor C as Customer
    participant GW as Gateway :8088

    SA->>GW: login (X-Tenant: platform)
    SA->>GW: GET /platform/catalogue
    SA->>GW: POST /platform/plans
    SA->>GW: POST /platform/tenants (slug, plan, first admin)
    GW-->>SA: PROVISIONING → ACTIVE (poll GET /platform/tenants/{id})
    SA->>GW: PUT features / limits / settings overrides (optional)

    AD->>GW: login (X-Tenant: id)
    AD->>GW: payment providers + bank/QR instructions, categories, coupons, staff

    V->>GW: register, POST /vendors (application)
    AD->>GW: POST /admin/vendors/{id}/review (approve)
    V->>GW: refresh token (now VENDOR_OWNER)
    V->>GW: products → submit; stock movements
    AD->>GW: approve products

    C->>GW: GET /tenant (features), browse products
    C->>GW: cart → checkout/preview → POST /orders
    C->>GW: pay (eSewa/Khalti redirect, or report a transfer, or cash on delivery)
    V->>GW: accept → dispatch
    AD->>GW: verify manual payments, delivery outcome, refunds
```

## 8. Error codes the frontend should handle everywhere

| HTTP | `code` | What to do |
|---|---|---|
| 401 | `UNAUTHORIZED` (missing or expired token) | Refresh the token, then retry once; otherwise go to sign-in |
| 403 | `TENANT_MISMATCH` | The token is for another marketplace: sign in again here |
| 403 | `TENANT_SUSPENDED` | Show "temporarily unavailable" |
| 403 | `TENANT_READ_ONLY` | Disable actions that change anything |
| 409 | `TENANT_NOT_READY` | "Being set up", retry shortly |
| 403 | `FEATURE_NOT_IN_PLAN` | Hide the option (it slipped past the `features` check) |
| 422 | `QUOTA_EXCEEDED` | "Your plan allows N …"; contact the platform |
| 400 | `VALIDATION_FAILED` | Show `errors[].message` next to `errors[].field` |
| 409 | `REQUEST_IN_PROGRESS` | The same request is still running; wait and retry with the same key |
| 422 | `IDEMPOTENCY_KEY_REUSED` | A bug: a new action needs a new key |
| 429 | `TOO_MANY_REQUESTS` | Back off (sign-in has a rate limit) |
| 429 | `CODE_RECENTLY_SENT`, `CODE_SEND_LIMIT` | Disable "send again" until `resendAfter` or for an hour |
| 503 | `SERVICE_UNAVAILABLE` | Retry later; show `traceId` |

The full list of each endpoint's codes is in Swagger, under each operation's responses.
