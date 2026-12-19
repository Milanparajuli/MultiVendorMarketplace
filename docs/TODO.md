# TODO

## Ask the accountant (blocks the VAT and store-invoice work)

Design: [architecture/vat-and-store-invoices.md](architecture/vat-and-store-invoices.md).

- [ ] Commission on the price excluding VAT (proposed) or on the full price (today's behaviour)?
- [ ] Marketplace-paid discount: store VAT on the full price (proposed) or on the discounted price?
- [ ] Are listed prices VAT-inclusive (proposed), or is VAT added at checkout?
- [ ] Which stores must send invoices through CBMS (turnover rules), and under whose login?
- [ ] Is the platform itself VAT-registered (13% on its subscription invoices, and CBMS for them)?
- [ ] Confirm TDS rate and base on store payouts (1%, s.95A).
- [ ] Confirm CBMS field names and response codes against IRD's current specification.

## To build

- [ ] Product tax class, store VAT registration, VAT frozen per order line
- [ ] Store invoices and credit notes, per-store sales book (today customers get no invoice for goods)
- [ ] CBMS sending, per store and for the marketplace
- [ ] 6 and 12 month plans, platform invoices and payments, paid add-ons ([design](architecture/platform-billing-and-cbms.md))

## Buyer trust and selling (planned 2026-12-19, not yet designed)

The refund and unpaid-order gaps are fixed (2026-12-19); next is the order link.

- [ ] Order link to share on TikTok/Messenger: product, phone code, address, pay or COD, no account needed
- [ ] Store verification with uploaded documents (registration, PAN, owner ID) and a badge saying what was checked
- [ ] Complaints and disputes: buyer uploads photos, marketplace decides, that payout stays frozen
- [ ] Public store record: orders delivered, return rate, time to ship
- [ ] Order and refund status by SMS
- [ ] Show buyer protection (payout held until the return window ends), verified-buyer reviews and returns on product and checkout pages
- [ ] Per-marketplace tax, currency and payment gateway settings (when a foreign buyer gives their rules)
- [ ] Shared seller network: one seller and stock list across marketplaces, both sides opt in (design first)

## Khalti integration (already coded: `payment-service/.../provider/KhaltiGateway.java`; sandbox run pending)

Agent task: before changing code, read the current docs from the web ([ePayment](https://docs.khalti.com/khalti-epayment/),
[getting started](https://docs.khalti.com/getting-started/), [refund](https://docs.khalti.com/api/refund/)) and compare
them with the code. Checked 2026-12-19.

- [ ] Create a sandbox merchant at <https://test-admin.khalti.com/#/join/merchant> (login OTP 987654), copy its secret key
      and save it in the marketplace's admin payment settings (not in a file or git)
- [ ] Run against `https://dev.khalti.com/api/v2/`: test IDs 9800000000–9800000005, MPIN 1111, OTP 987654, wallet only,
      amount at least Rs 10
- [ ] Test success, cancel, expired link, closed browser before return, and Pending; only lookup `Completed` marks paid
- [ ] Refunds: the code never calls Khalti's refund API (`/api/merchant-transaction/{transaction_id}/refund/`); add it,
      full and partial, or record that staff refund by hand in Khalti's dashboard
- [ ] Before going live: submit Khalti KYC, since production payments are capped at Rs 200 each until then

## eSewa integration (already coded: `payment-service/.../provider/EsewaGateway.java`; sandbox run pending)

Agent task: before changing code, read the current docs ([ePay](https://developer.esewa.com.np/pages/Epay),
[ePay v2](https://developer.esewa.com.np/pages/Epay-V2)). They need a real browser (JavaScript). Not yet read directly:
the values below come from the owner's notes and a web search (2026-12-19).

- [ ] Save product code `EPAYTEST` and the shared test secret `8gBm/:&EnhH.1/q` in the marketplace's admin payment settings
- [ ] Run against `https://rc-epay.esewa.com.np/api/epay/main/v2/form`; status check
      `https://rc.esewa.com.np/api/epay/transaction/status/` (both match `application.yaml`)
- [ ] Test wallet: ID 9711111111–3, or 9806800001–5 if refused (the two doc pages disagree); password `Test@123` or
      `Nepal@123`; MPIN 1122 (app only); token 123456
- [ ] Test success, failure, closed browser before return, Pending and a wrong signature; only status `COMPLETE` marks paid
- [ ] Refunds: the code reads `FULL_REFUND`/`PARTIAL_REFUND` but sends none; find out how eSewa refunds are made
- [ ] Before going live: apply for a merchant account (PAN/VAT, bank details) and enter the production keys

## Known gaps found in end-to-end testing

- [ ] Verifying a custom domain does not check DNS
- [ ] The cart accepts a quantity above the stock (checkout refuses it)
- [ ] Recording damage above the stock gives a misleading "below reserved" message
- [ ] App: an account with two-step sign-in cannot sign in (from code)
- [ ] App: no map pin or out-of-area handling, so distance delivery does not work (from code)
- [ ] App: push never arrives, no push token is registered (from code)
- [ ] App: the eSewa/Khalti return address differs from the web one (from code)

## Not yet tested

- [ ] eSewa and Khalti payments (need sandbox keys)

Checked on 2026-12-17: staff invitation (email, wrong-account refusal, accept, staff sees inventory only), daily order
limit and both notices, statement commission and to-pay columns with items, "Change photo" file picker.
