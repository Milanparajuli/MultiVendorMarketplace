#!/usr/bin/env python3
"""
Writes docs/frontend/api-reference.md: every public endpoint with its headers, parameters, request body (fields,
rules and an example), response data and error codes.

Source of truth: the OpenAPI documents the running services publish through the gateway, plus the controllers'
@PreAuthorize / @RequiresFeature annotations for who may call what. Run it after changing an API:

    scripts/generate-api-reference.py                       # gateway at http://localhost:8088
    scripts/generate-api-reference.py http://host:8088      # another gateway

Needs only Python 3 and the stack running with the development or local profile (Swagger is off in production).
"""
import json
import pathlib
import re
import sys
import urllib.request

SERVICES = ["tenant", "auth", "vendor", "catalog", "inventory", "order", "payment", "device", "communication", "scheduler", "transfer", "finance", "accounting"]
TITLES = {
    "tenant": "Marketplaces and plans (tenant-service)",
    "auth": "Accounts and sign-in (auth-service)",
    "vendor": "Vendors and stores (vendor-service)",
    "catalog": "Products and categories (catalog-service)",
    "inventory": "Stock (inventory-service)",
    "order": "Cart, checkout and orders (order-service)",
    "payment": "Payments and refunds (payment-service)",
    "device": "Devices and sign-in history (device-service)",
    "communication": "Notifications (communication-service)",
    "scheduler": "Background jobs (scheduler-service)",
    "transfer": "Warehouse transfers (transfer-service)",
    "finance": "Store earnings, settlement and payouts (finance-service)",
    "accounting": "Books, VAT, TDS and IRD invoices (accounting-service)",
}
STORE_PERMISSIONS = {"/api/v1/catalog/vendors/": "MANAGE_PRODUCTS", "/api/v1/inventory/vendors/": "MANAGE_INVENTORY",
                     "/api/v1/sales/vendors/": "MANAGE_ORDERS"}
SERVER = pathlib.Path(__file__).resolve().parent.parent
OUT = SERVER / "docs" / "frontend" / "api-reference.md"
GENERIC_CODES = {"VALIDATION_FAILED", "MALFORMED_REQUEST", "BAD_REQUEST", "UNAUTHORIZED", "FORBIDDEN", "NOT_FOUND",
                 "METHOD_NOT_ALLOWED", "PAYLOAD_TOO_LARGE", "UNSUPPORTED_MEDIA_TYPE", "TOO_MANY_REQUESTS",
                 "INTERNAL_ERROR", "SERVICE_UNAVAILABLE", "GATEWAY_TIMEOUT", "BAD_GATEWAY", "TENANT_NOT_FOUND",
                 "TENANT_MISMATCH", "TENANT_SUSPENDED", "TENANT_READ_ONLY", "TENANT_NOT_READY", "NOT_ACCEPTABLE"}


# ---- who may call what, from the controllers -------------------------------------------------------------------

MAPPING = re.compile(r'@(Get|Post|Put|Patch|Delete|Request)Mapping\s*(\((.*)\))?')
ROLE = re.compile(r"'([A-Z_]+)'")


def mapping_path(args):
    if not args:
        return ""
    m = re.search(r'(?:value\s*=\s*|path\s*=\s*|^)\s*"([^"]*)"', args)
    return m.group(1) if m else ""


def describe_rule(rule):
    if rule is None:
        return None
    if "SUPER_ADMIN" in rule:
        return "SUPER_ADMIN, with `X-Tenant: platform`"
    roles = ROLE.findall(rule)
    return " or ".join(roles) if roles else rule


def access_rules():
    """(METHOD, path) -> (roles text or None, [features])"""
    rules = {}
    for f in SERVER.glob("*-service/src/main/java/**/*Controller.java"):
        text = f.read_text()
        head, _, body = text.partition(" class ")
        base = ""
        for m in MAPPING.finditer(head):
            if m.group(1) == "Request":
                base = mapping_path(m.group(3))
        class_rule = re.search(r'@PreAuthorize\("(.*)"\)', head)
        class_rule = class_rule.group(1) if class_rule else None
        class_features = re.findall(r'@RequiresFeature\(Feature\.([A-Z_]+)\)', head)
        pending_rule, pending_features, pending = None, [], None
        for line in body.splitlines():
            s = line.strip()
            m = MAPPING.match(s)
            if m and m.group(1) != "Request":
                pending = (m.group(1).upper(), base + mapping_path(m.group(3)))
            elif m and m.group(1) == "Request" and pending is None:
                base = mapping_path(m.group(3))  # a nested mapping in an unusual layout; keep the latest
            r = re.match(r'@PreAuthorize\("(.*)"\)', s)
            if r:
                pending_rule = r.group(1)
            pending_features += re.findall(r'@RequiresFeature\(Feature\.([A-Z_]+)\)', s)
            if pending and re.match(r'(public\s+)?[\w<>\[\], ?.]+\s+\w+\s*\(', s) and not s.startswith("@"):
                method, path = pending
                path = re.sub(r'\{(\w+):[^}]*\}', r'{\1}', path) or "/"
                rules[(method, path)] = (describe_rule(pending_rule or class_rule), class_features + pending_features)
                pending_rule, pending_features, pending = None, [], None
    return rules


# ---- OpenAPI helpers --------------------------------------------------------------------------------------------

def fetch(gateway, service):
    url = f"{gateway}/docs/{service}-service/v3/api-docs/public"
    req = urllib.request.Request(url, headers={"X-Tenant": "platform", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)


class Spec:
    def __init__(self, doc):
        self.schemas = doc.get("components", {}).get("schemas", {})

    def resolve(self, schema):
        seen = 0
        while schema and "$ref" in schema and seen < 20:
            schema = self.schemas.get(schema["$ref"].split("/")[-1], {})
            seen += 1
        if schema and "allOf" in schema:
            merged = {"type": "object", "properties": {}, "required": []}
            for part in schema["allOf"]:
                p = self.resolve(part)
                merged["properties"].update(p.get("properties", {}))
                merged["required"] += p.get("required", [])
            return merged
        return schema or {}

    @staticmethod
    def ref_name(schema):
        if schema and "$ref" in schema:
            return schema["$ref"].split("/")[-1]
        if schema and schema.get("type") == "array" and "$ref" in schema.get("items", {}):
            return schema["items"]["$ref"].split("/")[-1]
        return None

    def type_of(self, schema):
        if not schema:
            return "any"
        if "$ref" in schema:
            target = self.resolve(schema)
            if "enum" in target:
                return "enum"
            return "object" if target.get("type", "object") == "object" else self.type_of(target)
        t = schema.get("type")
        if t == "array":
            return self.type_of(schema.get("items", {})) + "[]"
        if "enum" in schema:
            return "enum"
        fmt = schema.get("format")
        if t == "object" and "additionalProperties" in schema:
            return "map of " + self.type_of(schema["additionalProperties"])
        return f"{t} ({fmt})" if fmt and fmt not in ("int32", "int64") else (t or "object")

    def rules_of(self, schema, required):
        s = self.resolve(schema) if "$ref" in schema else schema
        items = s.get("items", {}) if s.get("type") == "array" else {}
        items = self.resolve(items) if "$ref" in items else items
        out = ["**required**"] if required else []
        enum = s.get("enum") or items.get("enum")
        if enum:
            out.append("one of " + ", ".join(f"`{e}`" for e in enum))
        for key, label in (("minLength", "min length"), ("maxLength", "max length"), ("minimum", "min"),
                           ("maximum", "max"), ("minItems", "min items"), ("maxItems", "max items")):
            if key in s and not (key == "minLength" and s[key] == 0):
                v = s[key]
                out.append(f"{label} {int(v) if isinstance(v, float) and v.is_integer() else v}")
        if "pattern" in s:
            out.append(f"pattern `{s['pattern']}`".replace("|", "\\|"))
        if "default" in s:
            out.append(f"default `{json.dumps(s['default'])}`")
        return "; ".join(out)

    def fields(self, schema, prefix="", depth=0, required=None):
        """Flattened (name, type, rules, description) rows of an object schema."""
        rows = []
        s = self.resolve(schema)
        if s.get("type") == "array":
            return self.fields(s.get("items", {}), prefix + "[]", depth, required)
        req = set(s.get("required", []))
        for name, prop in s.get("properties", {}).items():
            full = f"{prefix}.{name}" if prefix else name
            desc = clean(prop.get("description") or self.resolve(prop).get("description") or "")
            rows.append((full, self.type_of(prop), self.rules_of(prop, name in req), desc))
            target = self.resolve(prop)
            nested = target.get("items", {}) if target.get("type") == "array" else target
            nested = self.resolve(nested)
            if depth < 2 and nested.get("properties"):
                rows += self.fields(prop, full + ("[]" if target.get("type") == "array" else ""), depth + 1)
        return rows

    def example(self, schema, depth=0, name=""):
        s = self.resolve(schema)
        if "example" in s:
            return s["example"]
        if "enum" in s:
            return s["enum"][0]
        t = s.get("type", "object" if s.get("properties") else None)
        if t == "array":
            return [self.example(s.get("items", {}), depth + 1, name)]
        if t == "object" or s.get("properties"):
            if "additionalProperties" in s and not s.get("properties"):
                return {"KEY": self.example(s["additionalProperties"], depth + 1)}
            if depth > 3:
                return {}
            return {k: self.example(v, depth + 1, k) for k, v in s.get("properties", {}).items()}
        fmt = s.get("format")
        if t == "string":
            return {"uuid": "01a25983-0ebf-7582-8b31-38faa5830b6b", "date-time": "2026-12-09T10:00:00Z",
                    "date": "2026-12-09", "email": "someone@example.com", "uri": "https://example.com/x"
                    }.get(fmt, sample_text(name))
        if t == "integer":
            return 1
        if t == "number":
            return 100.00
        if t == "boolean":
            return True
        return None


def sample_text(name):
    n = name.lower()
    for key, value in (("email", "someone@example.com"), ("phone", "+9779812345678"), ("password", "a-strong-password-1"),
                       ("url", "https://example.com/x"), ("slug", "himalbazaar"), ("reason", "Explain why, at least five characters"),
                       ("note", "Optional note"), ("currency", "NPR"), ("code", "CODE1"), ("name", "Some name")):
        if key in n:
            return value
    return "text"


def clean(text):
    text = re.sub(r"\s+", " ", text or "").strip()
    return text.replace("|", "\\|")


def error_codes(responses):
    rows = []
    for status, resp in sorted(responses.items()):
        if not status.startswith(("4", "5")):
            continue
        codes = re.findall(r"- `([A-Z_]+)` — ([^\n]*)", resp.get("description", ""))
        specific = [(c, m) for c, m in codes if c not in GENERIC_CODES]
        if specific:
            rows += [(status, c, m) for c, m in specific]
    return rows


# ---- writing ------------------------------------------------------------------------------------------------------

def anchor(text):
    return re.sub(r"[^a-z0-9 -]", "", text.lower()).replace(" ", "-")


def render(gateway):
    rules = access_rules()
    out = []
    w = out.append
    w("# API reference for the frontend")
    w("")
    w("Generated by `scripts/generate-api-reference.py` from the services' OpenAPI documents and the")
    w("controllers' access rules: **do not edit by hand**, run the script again after changing an API.")
    w("")
    w("Read first: [the integration basics in the server README](../../README.md#frontend-integration)")
    w("(headers, tokens, responses, errors) and [the flow guide](tenant-and-commerce-flow.md) (which call comes")
    w("when). This file is the exact contract of each call. Swagger shows the same live at http://localhost:8088/docs.")
    w("")
    w("**Every request** goes to the gateway and carries `X-Tenant: <marketplace slug>` (or `platform` for the")
    w("super-admin), unless the frontend runs on the marketplace's own verified domain. **Signed in** means")
    w("`Authorization: Bearer <accessToken>`. Every response is the envelope")
    w("`{ status, code, message, data, errors, timestamp, traceId }`; the *Response* part below describes `data`.")
    w("The common errors every endpoint can return (400 `VALIDATION_FAILED`, 401 `UNAUTHORIZED`, 403 `FORBIDDEN`,")
    w("the marketplace status codes, 404, 429, 5xx) are explained once in the README; each service's own codes are")
    w("listed at the end of its section.")
    w("")
    w("## Contents")
    w("")
    specs = {}
    for s in SERVICES:
        specs[s] = fetch(gateway, s)
        w(f"- [{TITLES[s]}](#{anchor(TITLES[s])})")
    count = 0
    for s in SERVICES:
        doc = specs[s]
        spec = Spec(doc)
        w("")
        w(f"## {TITLES[s]}")
        service_errors = {}
        for path in sorted(doc["paths"], key=lambda p: (p.count("/admin/") + p.count("/platform/"), p)):
            for method, op in doc["paths"][path].items():
                count += 1
                method = method.upper()
                summary = clean(op.get("description") or op.get("summary") or "")
                first = re.split(r"(?<=\.)\s", summary, maxsplit=1)[0] if summary else ""
                w("")
                w(f"### `{method} {path}`")
                if first:
                    w("")
                    w(f"**{first}**")
                rest = summary[len(first):].strip()
                if rest:
                    w("")
                    w(rest)
                secured = op.get("security", doc.get("security"))
                role, features = rules.get((method, path), (None, []))
                w("")
                if secured == []:
                    who = "Public: no sign-in needed."
                elif role:
                    who = f"Signed in as {role}."
                elif "/vendors/{vendorId}" in path:
                    perm = re.findall(r"\b(MANAGE_[A-Z]+|VIEW_FINANCE)\b", summary)
                    perm = perm[0] if perm else next((v for k, v in STORE_PERMISSIONS.items() if path.startswith(k)), None)
                    who = ("Signed in as a member of store `{vendorId}`: its owner, or staff with "
                           f"`{perm}`" if perm else "Signed in as a member of store `{vendorId}`") + \
                          " (checked by the service; 403 `VENDOR_PERMISSION_DENIED` otherwise)."
                else:
                    who = "Signed in, any role (a customer account is enough)."
                w(f"- **Who:** {who}")
                if features:
                    w(f"- **Plan feature:** {', '.join(f'`{x}`' for x in features)} (403 `FEATURE_NOT_IN_PLAN` without it)")
                headers = ["`X-Tenant`"]
                if secured != []:
                    headers.append("`Authorization: Bearer <accessToken>`")
                params = [p for p in op.get("parameters", []) if p.get("in") != "header" or p["name"] != "X-Tenant"]
                for p in params:
                    if p.get("in") == "header":
                        headers.append(f"`{p['name']}`" + (" (**required**)" if p.get("required") else " (optional)"))
                if op.get("requestBody"):
                    headers.append("`Content-Type: application/json`")
                w(f"- **Headers:** {', '.join(headers)}")
                for p in params:
                    if p.get("in") == "header":
                        w(f"  - `{p['name']}`: {clean(p.get('description', ''))}")
                others = [p for p in params if p.get("in") in ("path", "query")]
                if others:
                    w("")
                    w("| Parameter | In | Type | Rules | Meaning |")
                    w("|---|---|---|---|---|")
                    for p in others:
                        sch = p.get("schema", {})
                        w(f"| `{p['name']}` | {p['in']} | {spec.type_of(sch)} | "
                          f"{spec.rules_of(sch, p.get('required', False))} | {clean(p.get('description', ''))} |")
                body = op.get("requestBody", {}).get("content", {})
                body = body.get("application/json") or next(iter(body.values()), None)
                if body:
                    schema = body.get("schema", {})
                    w("")
                    w(f"**Request body** (`{spec.ref_name(schema) or spec.type_of(schema)}`)")
                    rows = spec.fields(schema)
                    if rows:
                        w("")
                        w("| Field | Type | Rules | Meaning |")
                        w("|---|---|---|---|")
                        for name, typ, rl, desc in rows:
                            w(f"| `{name}` | {typ} | {rl} | {desc} |")
                    w("")
                    w("```json")
                    w(json.dumps(spec.example(schema), indent=2, ensure_ascii=False))
                    w("```")
                ok = next((r for st, r in sorted(op.get("responses", {}).items()) if st.startswith("2")), None)
                ok_status = next((st for st in sorted(op.get("responses", {})) if st.startswith("2")), "200")
                if ok:
                    content = next(iter(ok.get("content", {}).values()), {})
                    envelope = spec.resolve(content.get("schema", {}))
                    data = envelope.get("properties", {}).get("data")
                    w("")
                    if data:
                        name = spec.ref_name(data) or spec.type_of(data)
                        rows = spec.fields(data)
                        w(f"**Response** {ok_status}: `data` is `{name}`" + ("" if rows else "."))
                        if rows:
                            w("")
                            w("<details><summary>Fields</summary>")
                            w("")
                            w("| Field | Type | Meaning |")
                            w("|---|---|---|")
                            for fname, typ, _, desc in rows:
                                w(f"| `{fname}` | {typ} | {desc} |")
                            w("")
                            w("</details>")
                    else:
                        w(f"**Response** {ok_status}: `data` is `null`.")
                for err in error_codes(op.get("responses", {})):
                    service_errors.setdefault(err[1], err)
        if service_errors:
            w("")
            w(f"### Error codes of {s}-service")
            w("")
            w("Besides the common ones in the README. Each endpoint's description names the codes it is known for;")
            w("switch on `code`, and show `message` (it is written for the user).")
            w("")
            w("| HTTP | `code` | Message |")
            w("|---|---|---|")
            for st, c, m in sorted(service_errors.values()):
                w(f"| {st} | `{c}` | {clean(m)} |")
    return "\n".join(out) + "\n", count


def main():
    gateway = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8088").rstrip("/")
    text, count = render(gateway)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(text)
    print(f"{count} endpoints written to {OUT}")


if __name__ == "__main__":
    main()
