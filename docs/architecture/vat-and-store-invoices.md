# VAT on goods, mixed carts and store invoices

Status: **proposal, not built**. Rates and tax treatment must be confirmed by the marketplace's accountant.

## What exists today

- Products have no tax class and stores no VAT registration flag (`vendors.tax_number` is optional free text).
- Order lines store price, coupon share and commission, but no VAT.
- The only invoices are the marketplace's own: commission (to stores) and delivery (to customers). **Customers get no
  invoice for the goods**, although under the agent model each store is the seller and must issue one.
- Commission is a percentage of the full line price.

## Rules proposed

| Topic | Rule |
|---|---|
| Rate | The marketplace's dated VAT rate setting, default 13%. Frozen on each order line at checkout. |
| Tax class | Each product is `TAXABLE` (default) or `EXEMPT`. The store sets it; staff see it when approving the product. |
| Who charges VAT | Only a VAT-registered store, on its taxable products. A PAN-only store issues a bill with no VAT. |
| Prices | Listed prices **include** VAT. The customer pays exactly the price shown. |
| Line split | `vat = round(line × rate / (100 + rate))` half-up, `taxable = line − vat`. Exempt or PAN-only: `vat = 0`. |
| Rounding | Per line. Invoice totals are the sum of stored line values, never recalculated. |
| Marketplace discount | The marketplace pays it for the customer, so the store's sale stays the full price and VAT is on the full price. **Confirm with accountant** (the alternative treats it as a price reduction). |
| Commission | On the price **excluding** VAT, because the VAT is not the store's money. Changes today's behaviour. |
| Delivery | The marketplace's own service: taxable when the marketplace is VAT-registered, even if the goods are exempt. |

## Relations

```
customer_order 1─n vendor_order (one store's part) 1─n order_item (tax_class, vat_rate_bps, taxable, vat frozen)
vendor_order   1─1 store invoice (at delivery)      1─n invoice line ─1 order_item
return_request n─1 order_item                       1─1 store credit note
customer_order 1─1 delivery invoice (marketplace)
settlement     1─1 commission invoice (marketplace → store)
```

- A store invoice has its own gap-free number series **per store per fiscal year** and a snapshot of the store's name,
  address and PAN. `unique (vendor_order_id)` stops a second invoice.
- A cancelled or undelivered line is never invoiced. A return credits the stored VAT of those units; the last unit
  returned takes the rounding remainder, so credits never differ from the invoice.

## One order, followed to the last rupee

Commission 10%, VAT 13%, marketplace VAT-registered. Store A is VAT-registered, store B is PAN only.

| Item | Store | Price | Festival discount | Customer pays | Taxable | VAT | Exempt / no VAT |
|---|---|---|---|---|---|---|---|
| Headphones | A | 2,260.00 | 226.00 | 2,034.00 | 2,000.00 | 260.00 | |
| Textbook | A | 500.00 | | 500.00 | | | 500.00 |
| Rice | B | 1,000.00 | | 1,000.00 | | | 1,000.00 |
| Delivery | marketplace | 100.00 | | 100.00 | 88.50 | 11.50 | |
| **Total** | | | | **3,634.00** | | | |

| Payout | Store A | Store B |
|---|---|---|
| Goods (full price) | 2,760.00 | 1,000.00 |
| Commission on price excl. VAT | −250.00 | −100.00 |
| 13% VAT on commission | −32.50 | −13.00 |
| Store earns | 2,477.50 | 887.00 |
| TDS 1% on payout | −24.78 | −8.87 |
| Paid to store | 2,452.72 | 878.13 |

Where the 3,634.00 goes: stores 3,330.85; TDS to IRD 33.65; marketplace VAT to IRD 57.00 (32.50 + 13.00 + 11.50);
marketplace keeps 212.50 (commission 350.00 + delivery 88.50 − discount 226.00).

Store A files its own VAT: output 260.00 less input 32.50 (on commission) = 227.50. **The marketplace never pays a
store's goods VAT**; it passes the money through in the payout. Store B files no VAT and cannot claim the 13.00.

## IRD: is it store-wise?

**Yes, for the goods.** The store is the seller, so its invoices carry its PAN and go to IRD (CBMS) with that store's
own CBMS username and password. The marketplace sends only its commission and delivery invoices under its own PAN.
So CBMS credentials are stored per store (sealed with `PqcBox`) and once for the marketplace. Which stores must use
CBMS depends on IRD's turnover rules: **confirm with accountant**. Stores that need not are simply not sent.

## Build order

1. Tax class on products, VAT registration and PAN check on stores, VAT frozen on order lines, "includes VAT" in cart and
   checkout, commission base. Existing orders stay as they are (no invoices created for them).
2. Store invoices and credit notes: customer and seller download, the marketplace's template plus the store's identity,
   a per-store sales book (taxable, exempt, VAT) for the store's VAT return.
3. CBMS sending, per store and for the marketplace.

## Decisions needed

1. Commission on the price excluding VAT (proposed) or on the full price as now?
2. Marketplace discount: VAT on the full price (proposed) or on the discounted price?
3. Are listed prices VAT-inclusive (proposed), or is VAT added at checkout?
