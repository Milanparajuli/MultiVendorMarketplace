#!/usr/bin/env python3
"""Seed one demo marketplace through the public API, ready to shop in.

It creates the marketplace, a category tree, brands, three approved stores with products (variants, images,
specifications) that moderation approved, stock in two warehouses per store with transfers between them, a coupon and a storefront offer, and a
customer with a delivery address. Every step goes through the gateway, like the apps do, so the data obeys every rule.

Usage (stack running, from the repository root):
    python3 scripts/seed-demo.py .env [--slug himal] [--db-username himal_owner] [--password 'Demo-pass-123']

The super-admin login comes from BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD in the given env file. All demo
accounts share one password: the one given, or a new random one printed at the end. Product photos are placeholders
from picsum.photos.
"""
import argparse
import json
import random
import re
import uuid
import secrets
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

GW = "http://localhost:8088"


def read_env(path):
    out = {}
    for line in open(path):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            out[k] = v
    return out


def call(method, path, tenant, token=None, body=None, expect=(200, 201)):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(GW + path, data=data, method=method)
    req.add_header("X-Tenant", tenant)
    if data is not None:
        req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            status, payload = r.status, json.loads(r.read() or b"null")
    except urllib.error.HTTPError as e:
        status, payload = e.code, json.loads(e.read() or b"null")
    if status not in expect:
        sys.exit(f"FAILED {method} {path} -> {status}: {json.dumps(payload)[:800]}")
    return payload


def iso(dt):
    return dt.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def images(key):
    return [f"https://picsum.photos/seed/{key}-{i}/800/800" for i in range(1, 5)]


CATEGORIES = {
    "Electronics": (600, 7, ["Mobiles", "Laptops", "Audio", "Smart watches"]),
    "Fashion": (1200, 15, ["Men's clothing", "Women's clothing", "Footwear"]),
    "Home and kitchen": (1000, 10, ["Cookware", "Decor", "Bedding"]),
    "Beauty and health": (1100, 0, ["Skin care", "Hair care"]),
    "Groceries": (500, 0, ["Tea and coffee", "Spices"]),
    "Sports and outdoors": (900, 10, ["Trekking gear", "Fitness"]),
}

# Fictional brands made up for the demo.
BRANDS = [("Himal Tech", True), ("Sagarmatha Sound", True), ("Annapurna Apparel", True), ("Lumbini Living", True),
          ("Terai Organics", False), ("Everest Gear", True), ("Phewa Beauty", False), ("Kathmandu Kitchenware", False),
          ("Gorkha Footwear", False), ("Ilam Leaf", False)]

# (store, [(title, category, brand, description, specs, [(sku, variant name, price)] or price for a simple item)])
STORES = [
    ("Himal Electronics", "ELECTRONICS", [
        ("Himal X5 smartphone, 6.5-inch AMOLED", "Mobiles", "Himal Tech", "Fast, bright and built for long days: 5000 mAh battery, 50 MP camera and 33 W charging.",
         [("Display", "6.5-inch AMOLED, 120 Hz"), ("Battery", "5000 mAh"), ("Camera", "50 MP + 8 MP")],
         [("HX5-128-BLK", "128 GB, Midnight black", "32999.00"), ("HX5-256-BLK", "256 GB, Midnight black", "37999.00"),
          ("HX5-256-BLU", "256 GB, Glacier blue", "37999.00")]),
        ("Himal Lite 4G phone", "Mobiles", "Himal Tech", "A reliable everyday phone with a big battery and dual SIM.",
         [("Display", "6.1-inch LCD"), ("Battery", "4000 mAh")],
         [("HL4-64-GRY", "64 GB, Grey", "14999.00"), ("HL4-64-GRN", "64 GB, Green", "14999.00")]),
        ("Himal Book 14 laptop", "Laptops", "Himal Tech", "Thin 14-inch laptop for study and office work, with a full-day battery.",
         [("Processor", "8-core, 4.4 GHz"), ("Display", "14-inch FHD IPS"), ("Weight", "1.3 kg")],
         [("HB14-8-512", "8 GB RAM, 512 GB SSD", "74999.00"), ("HB14-16-512", "16 GB RAM, 512 GB SSD", "84999.00")]),
        ("Sagarmatha Buds Pro wireless earbuds", "Audio", "Sagarmatha Sound", "Active noise cancelling, 30 hours with the case, IPX5 sweat proof.",
         [("Battery", "8 h + 22 h case"), ("Water resistance", "IPX5")],
         [("SBP-WHT", "White", "6499.00"), ("SBP-BLK", "Black", "6499.00")]),
        ("Sagarmatha Boom portable speaker", "Audio", "Sagarmatha Sound", "Room-filling sound and deep bass in a speaker you can take trekking.",
         [("Output", "20 W"), ("Battery", "12 h")], "4999.00"),
        ("Sagarmatha Studio over-ear headphones", "Audio", "Sagarmatha Sound", "Closed-back headphones with soft cushions for long listening.",
         [("Driver", "40 mm"), ("Cable", "1.2 m detachable")], "3499.00"),
        ("Himal Fit smart watch", "Smart watches", "Himal Tech", "Heart rate, SpO2, sleep and 100 sports modes; 10-day battery.",
         [("Display", "1.8-inch AMOLED"), ("Battery", "10 days")],
         [("HFW-BLK", "Black strap", "7999.00"), ("HFW-PNK", "Pink strap", "7999.00")]),
        ("Himal 20000 mAh power bank", "Mobiles", "Himal Tech", "Charge a phone four times over; two USB-C ports with fast charging.",
         [("Capacity", "20000 mAh"), ("Output", "22.5 W")], "2799.00"),
    ]),
    ("Annapurna Fashion House", "FASHION", [
        ("Men's cotton kurta", "Men's clothing", "Annapurna Apparel", "Breathable handloom cotton kurta for festivals and everyday wear.",
         [("Material", "100% cotton"), ("Fit", "Regular")],
         [("AK-M-WHT", "M, White", "2499.00"), ("AK-L-WHT", "L, White", "2499.00"), ("AK-XL-WHT", "XL, White", "2599.00"),
          ("AK-L-MRN", "L, Maroon", "2499.00")]),
        ("Women's pashmina shawl", "Women's clothing", "Annapurna Apparel", "Soft, warm shawl woven from fine pashmina blend.",
         [("Material", "Pashmina blend"), ("Size", "200 x 70 cm")],
         [("APS-RED", "Red", "4500.00"), ("APS-BEI", "Beige", "4500.00"), ("APS-TEA", "Teal", "4500.00")]),
        ("Men's down jacket", "Men's clothing", "Everest Gear", "Lightweight 650-fill down jacket that packs into its own pocket.",
         [("Fill", "650 fill power"), ("Weight", "380 g")],
         [("EDJ-M-BLK", "M, Black", "8999.00"), ("EDJ-L-BLK", "L, Black", "8999.00"), ("EDJ-L-ORG", "L, Orange", "8999.00")]),
        ("Women's printed kurti", "Women's clothing", "Annapurna Apparel", "Rayon kurti with block print, easy to wash.",
         [("Material", "Rayon"), ("Care", "Machine wash cold")],
         [("AWK-S", "S", "1899.00"), ("AWK-M", "M", "1899.00"), ("AWK-L", "L", "1899.00")]),
        ("Gorkha leather boots", "Footwear", "Gorkha Footwear", "Hand-stitched leather boots with a grippy rubber sole.",
         [("Upper", "Full-grain leather"), ("Sole", "Rubber")],
         [("GLB-41", "EU 41", "6999.00"), ("GLB-42", "EU 42", "6999.00"), ("GLB-43", "EU 43", "6999.00")]),
        ("Everyday canvas sneakers", "Footwear", "Gorkha Footwear", "Light canvas sneakers for college and city walks.",
         [("Upper", "Canvas")], [("GCS-40", "EU 40", "2299.00"), ("GCS-42", "EU 42", "2299.00")]),
        ("Trekking backpack 45 L", "Trekking gear", "Everest Gear", "Ventilated back, rain cover and hip-belt pockets: ready for Annapurna.",
         [("Volume", "45 L"), ("Weight", "1.4 kg")], "7499.00"),
        ("Yoga mat, 6 mm", "Fitness", "Everest Gear", "Non-slip mat with carry strap.", [("Thickness", "6 mm")],
         [("EYM-PUR", "Purple", "1999.00"), ("EYM-GRN", "Green", "1999.00")]),
    ]),
    ("Lumbini Home and Living", "HOME", [
        ("Pressure cooker, 5 L", "Cookware", "Kathmandu Kitchenware", "Heavy-gauge aluminium cooker with safety valve; for gas and induction.",
         [("Capacity", "5 L"), ("Base", "Induction-ready")], "3299.00"),
        ("Non-stick kadai with lid", "Cookware", "Kathmandu Kitchenware", "Three-layer non-stick coating, cool-touch handles.",
         [("Diameter", "26 cm")], [("KNK-24", "24 cm", "2199.00"), ("KNK-28", "28 cm", "2699.00")]),
        ("Copper water bottle", "Cookware", "Kathmandu Kitchenware", "Pure copper bottle, leak proof, 1 litre.", [("Capacity", "1 L")], "1599.00"),
        ("Hand-knotted Tibetan rug", "Decor", "Lumbini Living", "Wool rug knotted by hand in Kathmandu.",
         [("Material", "Himalayan wool"), ("Knots", "100 per sq inch")],
         [("LTR-3X5", "3 x 5 ft", "18500.00"), ("LTR-4X6", "4 x 6 ft", "28500.00")]),
        ("Singing bowl set", "Decor", "Lumbini Living", "Hand-hammered bowl with mallet and cushion.",
         [("Diameter", "12 cm")], [("LSB-S", "Small", "3500.00"), ("LSB-M", "Medium", "5500.00")]),
        ("Cotton bedsheet set, double", "Bedding", "Lumbini Living", "Bedsheet with two pillow covers, 180 thread count.",
         [("Size", "90 x 100 in")], [("LBS-BLU", "Blue", "2899.00"), ("LBS-GRY", "Grey", "2899.00")]),
        ("Ilam first flush green tea, 250 g", "Tea and coffee", "Ilam Leaf", "Hand-picked spring tea from Ilam's hills.",
         [("Weight", "250 g"), ("Origin", "Ilam")], "899.00"),
        ("Organic timur pepper, 100 g", "Spices", "Terai Organics", "Citrusy Nepali Sichuan pepper, sun dried.", [("Weight", "100 g")], "349.00"),
        ("Herbal face wash", "Skin care", "Phewa Beauty", "Neem and turmeric face wash for daily use.", [("Volume", "150 ml")], "549.00"),
        ("Argan hair oil", "Hair care", "Phewa Beauty", "Light oil that tames frizz without grease.", [("Volume", "100 ml")], "899.00"),
    ]),
    ("Pokhara Outdoor and Wellness", "OUTDOOR", [
        ("Trekking poles, pair", "Trekking gear", "Everest Gear", "Aluminium poles with cork grips and quick locks.",
         [("Length", "65-135 cm"), ("Weight", "520 g a pair")], [("EPT-BLK", "Black", "3499.00"), ("EPT-RED", "Red", "3499.00")]),
        ("Four-season sleeping bag", "Trekking gear", "Everest Gear", "Rated to -15 degC for high camps; compression sack included.",
         [("Comfort", "-8 degC"), ("Weight", "1.8 kg")], [("ESB-R", "Regular", "11999.00"), ("ESB-L", "Long", "12999.00")]),
        ("Two-person trekking tent", "Trekking gear", "Everest Gear", "Freestanding tent that pitches in five minutes, with a full rain fly.",
         [("Sleeps", "2"), ("Weight", "2.4 kg")], "15999.00"),
        ("Adjustable dumbbells, 20 kg", "Fitness", "Everest Gear", "Pair of spin-lock dumbbells with plates, 2 to 10 kg each.",
         [("Total weight", "20 kg")], "6499.00"),
        ("Skipping rope with counter", "Fitness", "Everest Gear", "Ball-bearing rope with a digital jump counter.",
         [("Length", "3 m adjustable")], "899.00"),
        ("Vitamin C face serum", "Skin care", "Phewa Beauty", "Brightening serum with 10% vitamin C and hyaluronic acid.",
         [("Volume", "30 ml")], [("PVC-30", "30 ml", "1299.00"), ("PVC-50", "50 ml", "1899.00")]),
        ("Sunscreen SPF 50", "Skin care", "Phewa Beauty", "Light, non-greasy sunscreen for trekking and city days.",
         [("Volume", "80 ml"), ("Protection", "SPF 50 PA+++")], "799.00"),
        ("Herbal shampoo", "Hair care", "Phewa Beauty", "Reetha and shikakai shampoo without sulphates.",
         [("Volume", "300 ml")], [("PHS-300", "300 ml", "649.00"), ("PHS-600", "600 ml", "1099.00")]),
        ("Ilam orthodox black tea, 500 g", "Tea and coffee", "Ilam Leaf", "Full-leaf black tea with a malty, honeyed cup.",
         [("Weight", "500 g")], "1299.00"),
        ("Himalayan arabica coffee, 250 g", "Tea and coffee", "Terai Organics", "Medium-roast arabica grown in Gulmi; whole beans or ground.",
         [("Weight", "250 g")], [("TAC-WB", "Whole beans", "1149.00"), ("TAC-GR", "Ground", "1149.00")]),
        ("Organic turmeric powder, 200 g", "Spices", "Terai Organics", "Stone-ground turmeric from Terai farms.",
         [("Weight", "200 g")], "299.00"),
        ("Jimbu and spice gift box", "Spices", "Terai Organics", "Jimbu, timur, cumin and garam masala in a gift box.",
         [("Items", "4 jars")], "1499.00"),
    ]),
]

# Each store's second warehouse: (name, code, city); the first is the main warehouse every store gets.
SECOND_WAREHOUSE = [("Pokhara depot", "PKR-1", "Pokhara"), ("Biratnagar depot", "BRT-1", "Biratnagar"),
                    ("Butwal depot", "BTW-1", "Butwal"), ("Lakeside store room", "LKS-1", "Pokhara")]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("env_file")
    parser.add_argument("--slug", default="himal")
    parser.add_argument("--db-username", default=None, help="the marketplace's database login (default <slug>_owner)")
    parser.add_argument("--password")
    args = parser.parse_args()
    env = read_env(args.env_file)
    slug = args.slug
    pw = args.password or ("Demo-" + secrets.token_hex(5) + "-1")
    rnd = random.Random(slug)

    sa = call("POST", "/api/v1/auth/login", "platform", body={"email": env["BOOTSTRAP_ADMIN_EMAIL"],
                                                                "password": env["BOOTSTRAP_ADMIN_PASSWORD"]})["data"]["accessToken"]
    existing = call("GET", f"/api/v1/platform/tenants?q={slug}", "platform", sa)["data"]
    rows = existing.get("content", existing) if isinstance(existing, dict) else existing
    if any(t.get("slug") == slug for t in rows):
        sys.exit(f"A marketplace '{slug}' already exists. Pass --slug to seed another one.")
    plans = call("GET", "/api/v1/platform/plans", "platform", sa)["data"]
    plans = plans if isinstance(plans, list) else plans["content"]
    plan = max((p for p in plans if p.get("active", True)), key=lambda p: len(p.get("features", [])))["code"]
    tenant = call("POST", "/api/v1/platform/tenants", "platform", sa, {
        "slug": slug, "planCode": plan,
        "profile": {"name": "Himal Bazaar", "legalName": "Himal Bazaar Pvt. Ltd.", "contactEmail": f"hello@{slug}.test",
                    "contactPhone": "+9779801000000"},
        "admin": {"email": f"admin@{slug}.test", "fullName": "Asha Admin", "phone": "+9779801000001", "password": pw},
        # Its own database login (owner of mvm_t_<slug> only); the password is generated by tenant-service.
        "database": {"username": args.db_username or slug.replace("-", "_") + "_owner"}})["data"]
    for _ in range(90):
        t = call("GET", f"/api/v1/platform/tenants/{tenant['id']}", "platform", sa)["data"]
        if t["status"] == "ACTIVE":
            break
        time.sleep(1)
    else:
        sys.exit("The marketplace did not become ACTIVE in 90 s; check tenant-service.")
    tid = tenant["id"]  # X-Tenant takes the id; the slug is only for web addresses
    print(f"marketplace {slug} on plan {plan}")
    admin = call("POST", "/api/v1/auth/login", tid, body={"email": f"admin@{slug}.test", "password": pw})["data"]["accessToken"]

    # Categories, two levels.
    cat = {}
    for root, (rate, window, children) in CATEGORIES.items():
        rid = call("POST", "/api/v1/admin/catalog/categories", tid, admin,
                   {"name": root, "commissionRateBps": rate, "returnWindowDays": window})["data"]["id"]
        cat[root] = rid
        for child in children:
            cat[child] = call("POST", "/api/v1/admin/catalog/categories", tid, admin,
                              {"parentId": rid, "name": child, "commissionRateBps": rate, "returnWindowDays": window})["data"]["id"]
    print(f"{len(cat)} categories")

    brand = {}
    for name, featured in BRANDS:
        key = name.lower().replace(" ", "-")
        brand[name] = call("POST", "/api/v1/admin/catalog/brands", tid, admin,
                           {"name": name, "featured": featured, "logoUrl": f"https://picsum.photos/seed/brand-{key}/240/240"})["data"]["id"]
    print(f"{len(brand)} brands")

    products_total = 0
    for n, (store, code, items) in enumerate(STORES, start=1):
        email = f"store{n}@{slug}.test"
        phone = f"+97798020000{n:02d}"
        reg = call("POST", "/api/v1/auth/register", tid, body={"email": email, "phone": phone, "fullName": f"{store} Owner", "password": pw})["data"]
        owner = reg["accessToken"]
        vendor = call("POST", "/api/v1/vendors", tid, owner, {"application": {
            "businessName": store, "ownerName": f"{store} Owner", "contactEmail": email, "contactPhone": phone,
            "businessAddress": "New Road, Kathmandu", "pickupAddress": "New Road, Kathmandu", "registrationNumber": f"REG-{n:04d}",
            "taxNumber": f"60{n:07d}", "categories": [code]}, "agreementVersion": "2026-11", "acceptAgreement": True})["data"]["id"]
        acct = call("POST", f"/api/v1/vendors/{vendor}/payout-accounts", tid, owner, {"method": "BANK_TRANSFER", "accountName": store,
                                                                                       "accountNumber": f"01000{n:05d}", "bankName": "Demo Bank"})["data"]["id"]
        call("POST", f"/api/v1/admin/vendors/{vendor}/payout-accounts/{acct}/verify", tid, admin)
        call("POST", f"/api/v1/admin/vendors/{vendor}/review", tid, admin, {"decision": "APPROVE", "reason": "Demo store"})
        owner = call("POST", "/api/v1/auth/refresh", tid, body={"refreshToken": reg["refreshToken"]})["data"]["accessToken"]

        skus = 0
        for title, category, brand_name, description, specs, sale in items:
            key = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")[:40]
            content = {"categoryId": cat[category], "brandId": brand[brand_name], "title": title, "description": description,
                       "images": images(key), "specifications": [{"name": a, "value": b} for a, b in specs]}
            if isinstance(sale, str):
                body = {"content": content, "simple": {"sku": f"S{n}-{products_total:03d}", "price": sale}}
                skus += 1
            else:
                body = {"content": content, "variants": [{"sku": s, "name": v, "price": p} for s, v, p in sale]}
                skus += len(sale)
            pid = call("POST", f"/api/v1/catalog/vendors/{vendor}/products", tid, owner, body)["data"]["id"]
            call("POST", f"/api/v1/catalog/vendors/{vendor}/products/{pid}/submit", tid, owner)
            call("POST", f"/api/v1/admin/catalog/products/{pid}/approve", tid, admin)
            products_total += 1

        # Stock: inventory learns of each SKU from catalog's events; wait for all of them, then restock.
        items_path = f"/api/v1/inventory/vendors/{vendor}/items"
        for _ in range(60):
            stock = call("GET", items_path + "?page=0&size=100", tid, owner)["data"]["content"]
            if len(stock) >= skus:
                break
            time.sleep(1)
        # Two warehouses: the main one every store has, and a depot in another city.
        wh_path = f"/api/v1/inventory/vendors/{vendor}/warehouses"
        whs = call("GET", wh_path, tid, owner)["data"]
        main_wh = next((w for w in whs if w.get("main")), whs[0])["id"]
        name, code, city = SECOND_WAREHOUSE[n - 1]
        depot = call("POST", wh_path, tid, owner, {"name": name, "code": code, "province": "Gandaki" if city == "Pokhara" else "Koshi" if city == "Biratnagar" else "Lumbini",
                                                    "district": city, "city": city, "area": "Main road", "phone": f"+97761{n:06d}"})["data"]["id"]
        for i, item in enumerate(stock):
            qty = 3 if i % 7 == 3 else rnd.randint(12, 60)   # a few low-stock lines for the reports
            call("POST", f"{items_path}/{item['variantId']}/movements", tid, owner,
                 {"type": "RESTOCK", "quantity": qty, "warehouseId": main_wh, "reason": "Opening stock"})
            if i % 2 == 0:
                call("POST", f"{items_path}/{item['variantId']}/movements", tid, owner,
                     {"type": "RESTOCK", "quantity": rnd.randint(5, 20), "warehouseId": depot, "reason": "Opening stock"})
        # One transfer from the main warehouse to the depot, received; and one still on its way.
        tr_path = f"/api/v1/transfers/vendors/{vendor}"
        movable = [it for it in stock if it.get("physical", 0) >= 0][:3]
        for received in (True, False):
            lines = [{"variantId": it["variantId"], "quantity": 2} for it in (movable[:2] if received else movable[2:3] or movable[:1])]
            t = call("POST", tr_path, tid, owner, {"requestId": str(uuid.uuid4()), "transfer": {
                "fromWarehouseId": main_wh, "toWarehouseId": depot, "note": "Stock for the depot", "lines": lines}})["data"]
            call("POST", f"{tr_path}/{t['id']}/dispatch", tid, owner)
            if received:
                call("POST", f"{tr_path}/{t['id']}/receive", tid, owner,
                     {"lines": [{"variantId": l["variantId"], "received": 2, "damaged": 0} for l in lines], "note": "All arrived"})
        print(f"store {store}: {len(items)} products, {len(stock)} SKUs, 2 warehouses, 2 transfers (owner {email})")

    # A customer ready to check out.
    cust = call("POST", "/api/v1/auth/register", tid, body={"email": f"customer@{slug}.test", "phone": "+9779803000001",
                                                               "fullName": "Sita Sharma", "password": pw})["data"]["accessToken"]
    call("POST", "/api/v1/addresses", tid, cust, {"label": "Home", "recipientName": "Sita Sharma", "phone": "+9779803000001",
                                                   "province": "Bagmati", "district": "Kathmandu", "city": "Kathmandu",
                                                   "area": "Baneshwor-10", "landmark": "Near the big gate", "makeDefault": True})

    now = datetime.now(timezone.utc)
    call("POST", "/api/v1/admin/coupons", tid, admin, {"code": "DASHAIN10", "description": "10% off, up to Rs 1,500",
                                                        "discountType": "PERCENT", "discountValue": "1000", "maxDiscount": "1500",
                                                        "minOrderValue": "2000", "startsAt": iso(now - timedelta(minutes=1)),
                                                        "endsAt": iso(now + timedelta(days=30)), "perCustomerLimit": 3, "active": True})
    call("POST", "/api/v1/admin/campaigns", tid, admin, {
        "title": "Dashain Mega Sale", "body": "Up to 10% off everything, up to Rs 1,500 per order.", "link": "/products",
        "imageUrl": "https://picsum.photos/seed/dashain-sale/1600/600", "couponCode": "DASHAIN10", "audience": "CUSTOMERS",
        "showOnStorefront": True, "endsAt": iso(now + timedelta(days=30))})
    call("POST", "/api/v1/admin/campaigns", tid, admin, {
        "title": "Free trekking checklist", "body": "Buy any trekking gear this month and get our Annapurna checklist.",
        "link": "/products", "imageUrl": "https://picsum.photos/seed/trek-offer/1600/600", "audience": "EVERYONE",
        "showOnStorefront": True, "endsAt": iso(now + timedelta(days=14))})

    print()
    print(f"Done: {products_total} products in {len(STORES)} stores.")
    print(f"Storefront:  http://{slug}.localhost:3000")
    print(f"Password for every account below: {pw}")
    print(f"  admin      admin@{slug}.test")
    for n, (store, _, _) in enumerate(STORES, start=1):
        print(f"  store {n}    store{n}@{slug}.test   ({store})")
    print(f"  customer   customer@{slug}.test   (address saved; coupon DASHAIN10)")


if __name__ == "__main__":
    main()
