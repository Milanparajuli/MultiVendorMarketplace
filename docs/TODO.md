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

## Known gaps found in end-to-end testing

- [ ] A received return does not create the refund by itself
- [ ] A cash-on-delivery refund is booked from cash with riders
- [ ] Verifying a custom domain does not check DNS
- [ ] A seller can accept a bank-transfer order that is still unpaid
- [ ] The cart accepts a quantity above the stock (checkout refuses it)
- [ ] Recording damage above the stock gives a misleading "below reserved" message

## Not yet tested

- [ ] eSewa and Khalti payments (need sandbox keys)

Checked on 2026-12-17: staff invitation (email, wrong-account refusal, accept, staff sees inventory only), daily order
limit and both notices, statement commission and to-pay columns with items, "Change photo" file picker.
