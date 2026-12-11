package com.multivendor.marketplace.catalog.imports;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.event.CatalogEvents;
import com.multivendor.marketplace.catalog.moderation.ContentScreen;
import com.multivendor.marketplace.catalog.product.Product;
import com.multivendor.marketplace.catalog.product.ProductCommands;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.product.Specification;
import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bulk product import from a CSV file: one row per variant, rows of one product share a {@code handle}. The first
 * row of a product carries its details (title, description, category, brand, images, specifications); later rows only
 * need sku, variant and price. A product of one row without a variant name is sold as a single item.
 *
 * <p>Everything is checked first and every problem is reported with its line; nothing is written unless the whole
 * file is clean (a dry run only checks). The products are created as drafts (or sent for review), each exactly as if
 * typed in, in one transaction. Opening stock ({@code MAIN:20|Pokhara shop:5}: each warehouse by the code or name the store gave it; a bare number is the main warehouse) goes
 * to inventory as one event, applied there as RESTOCK movements.
 */
@Component
public class ProductImport {

    public static final int MAX_ROWS = 2000;
    public static final int MAX_PRODUCTS = 300;
    static final int MAX_PROBLEMS = 200;
    static final List<String> COLUMNS = List.of("handle", "title", "description", "category", "brand", "images", "specifications",
            "sku", "variant", "price", "stock");
    private static final List<String> REQUIRED = List.of("handle", "sku", "price");
    private static final java.util.regex.Pattern SAFE = java.util.regex.Pattern.compile("^[^<>\\p{Cntrl}]*$");
    private static final java.util.regex.Pattern MULTILINE = java.util.regex.Pattern.compile("^[^<>\\x00-\\x09\\x0B\\x0C\\x0E-\\x1F\\x7F]*$");
    private static final java.util.regex.Pattern SKU = java.util.regex.Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");
    private static final java.util.regex.Pattern URL = java.util.regex.Pattern.compile("^https://[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?/[^\\s<>\"']{0,480}$");
    private static final java.util.regex.Pattern HANDLE = java.util.regex.Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$");
    private static final java.util.regex.Pattern WAREHOUSE = java.util.regex.Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N} ._&'()-]{0,79}$");

    private final JdbcClient jdbc;
    private final ProductService products;
    private final ContentScreen screen;
    private final VendorAccess access;
    private final CatalogEvents events;
    private final AuditTrail audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ProductImport(JdbcClient jdbc, ProductService products, ContentScreen screen, VendorAccess access, CatalogEvents events,
                         AuditTrail audit, PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbc = jdbc;
        this.products = products;
        this.screen = screen;
        this.access = access;
        this.events = events;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public record Problem(int line, String column, String message) {
    }

    public record ImportedProduct(UUID id, String handle, String title, String status, int variants) {
    }

    /** importId is null for a dry run or a file with problems. */
    public record Result(UUID importId, boolean dryRun, int rows, int products, int variants, int stockLines,
                         List<Problem> problems, List<ImportedProduct> created) {
    }

    record Item(int line, String sku, String name, BigDecimal price, Map<String, Integer> stock) {
    }

    record Planned(String handle, int line, ProductCommands.Content content, List<Item> items) {
        boolean simple() {
            return items.size() == 1 && items.getFirst().name().isEmpty();
        }
    }

    /** The CSV template, with a header and example rows. */
    public static String template() {
        return String.join(",", COLUMNS) + "\r\n"
                + "dhaka-topi,Dhaka topi,Hand-woven Palpali dhaka cap.,Fashion > Accessories,,https://example.com/topi.jpg,"
                + "\"Material: cotton | Origin: Palpa\",TOPI-S,Small,850,MAIN:10|Pokhara shop:5\r\n"
                + "dhaka-topi,,,,,,,TOPI-M,Medium,850,MAIN:12\r\n"
                + "dhaka-topi,,,,,,,TOPI-L,Large,900,8\r\n"
                + "copper-jug,Copper water jug,Hammered copper jug, 1.5 litres.,Home > Kitchen,,https://example.com/jug.jpg,"
                + "Capacity: 1.5 L,JUG-15,,2400,MAIN:6\r\n";
    }

    public Result run(UUID vendorId, String fileName, String text, boolean dryRun, boolean submit) {
        UUID actor = access.requireActive(vendorId, ProductService.PERMISSION);
        List<Problem> problems = new ArrayList<>();
        List<Csv.Row> rows;
        try {
            rows = Csv.parse(text);
        } catch (Csv.MalformedCsvException ex) {
            return new Result(null, dryRun, 0, 0, 0, 0, List.of(new Problem(ex.line(), null, ex.getMessage())), List.of());
        }
        if (rows.isEmpty()) {
            return new Result(null, dryRun, 0, 0, 0, 0, List.of(new Problem(1, null, "the file is empty")), List.of());
        }
        Map<String, Integer> header = new LinkedHashMap<>();
        List<String> names = rows.getFirst().fields();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i).strip().toLowerCase(Locale.ROOT);
            if (!COLUMNS.contains(name)) {
                problems.add(new Problem(1, names.get(i), "unknown column; the columns are " + String.join(", ", COLUMNS)));
            } else if (header.putIfAbsent(name, i) != null) {
                problems.add(new Problem(1, name, "column appears twice"));
            }
        }
        REQUIRED.stream().filter(c -> !header.containsKey(c)).forEach(c -> problems.add(new Problem(1, c, "required column is missing")));
        List<Csv.Row> data = rows.subList(1, rows.size());
        if (data.size() > MAX_ROWS) {
            problems.add(new Problem(1, null, "at most " + MAX_ROWS + " rows per file"));
        }
        if (!problems.isEmpty() || data.isEmpty()) {
            if (data.isEmpty() && problems.isEmpty()) {
                problems.add(new Problem(1, null, "the file has a header but no products"));
            }
            return new Result(null, dryRun, data.size(), 0, 0, 0, problems, List.of());
        }
        List<Planned> plan = plan(vendorId, header, data, problems);
        int variantCount = plan.stream().mapToInt(p -> p.items().size()).sum();
        int stockLines = plan.stream().flatMap(p -> p.items().stream()).mapToInt(i -> i.stock().size()).sum();
        if (problems.size() > MAX_PROBLEMS) {
            problems.subList(MAX_PROBLEMS, problems.size()).clear();
        }
        if (dryRun || !problems.isEmpty()) {
            return new Result(null, dryRun, data.size(), plan.size(), variantCount, stockLines, problems, List.of());
        }
        UUID importId = UuidV7.generate();
        List<ImportedProduct> created = tx.execute(status -> apply(vendorId, actor, importId, fileName, data.size(), plan, submit));
        return new Result(importId, false, data.size(), plan.size(), variantCount, stockLines, List.of(), created);
    }

    private List<ImportedProduct> apply(UUID vendorId, UUID actor, UUID importId, String fileName, int rowCount, List<Planned> plan,
                                        boolean submit) {
        List<ImportedProduct> created = new ArrayList<>();
        List<CatalogEvents.StockLine> stock = new ArrayList<>();
        for (Planned p : plan) {
            Product product;
            try {
                if (p.simple()) {
                    Item item = p.items().getFirst();
                    product = products.create(vendorId, p.content(), List.of(), new ProductCommands.SimpleItem(item.sku(), item.price()));
                } else {
                    product = products.create(vendorId, p.content(),
                            p.items().stream().map(i -> new ProductCommands.NewVariant(i.sku(), i.name(), i.price())).toList(), null);
                }
                if (submit) {
                    product = products.submit(vendorId, product.getId());
                }
            } catch (BusinessException ex) {
                String detail = ex.getFieldErrors().isEmpty() ? ex.getMessage()
                        : ex.getFieldErrors().stream().map(e -> e.field() + " " + e.message()).reduce((a, b) -> a + "; " + b).orElse("");
                throw new BusinessException(CatalogErrorCode.IMPORT_INVALID, CatalogErrorCode.IMPORT_INVALID.defaultMessage(),
                        List.of(new ApiFieldError("line " + p.line(), ex.getErrorCode().toString(), detail)));
            }
            Map<String, UUID> ids = new LinkedHashMap<>();
            if (p.simple()) {
                ids.put(p.items().getFirst().sku().toUpperCase(Locale.ROOT), product.getId());
            } else {
                jdbc.sql("select upper(sku) as sku, id from product_variants where product_id = :p").param("p", product.getId())
                        .query((rs, n) -> Map.entry(rs.getString("sku"), rs.getObject("id", UUID.class))).list()
                        .forEach(e -> ids.put(e.getKey(), e.getValue()));
            }
            for (Item item : p.items()) {
                UUID variantId = ids.get(item.sku().toUpperCase(Locale.ROOT));
                item.stock().forEach((code, qty) -> stock.add(new CatalogEvents.StockLine(variantId, code, qty)));
            }
            created.add(new ImportedProduct(product.getId(), p.handle(), product.getTitle(), product.getStatus().name(), p.items().size()));
        }
        if (!stock.isEmpty()) {
            events.stockImported(new CatalogEvents.StockImported(importId, vendorId, actor.toString(), stock));
        }
        jdbc.sql("""
                        insert into product_imports (id, vendor_id, file_name, rows_read, products, created, stock_lines, submitted, created_by, created_at)
                        values (:id, :v, :f, :rows, :products, :created, :stock, :submitted, :by, :now)""")
                .param("id", importId).param("v", vendorId).param("f", fileName).param("rows", rowCount).param("products", plan.size())
                .param("created", created.size()).param("stock", stock.size()).param("submitted", submit).param("by", actor.toString())
                .param("now", Timestamp.from(clock.instant())).update();
        audit.record("PRODUCTS_IMPORTED", "PRODUCT_IMPORT", importId,
                Map.of("vendorId", vendorId, "products", created.size(), "stockLines", stock.size(), "file", fileName));
        return created;
    }

    private List<Planned> plan(UUID vendorId, Map<String, Integer> header, List<Csv.Row> data, List<Problem> problems) {
        CategoryNames categories = new CategoryNames(jdbc.sql("select id, parent_id, name, active from categories")
                .query(CategoryNames.Node.class).list());
        Map<String, UUID> brands = new LinkedHashMap<>();
        jdbc.sql("select id, name from brands where active").query((rs, n) -> Map.entry(rs.getString("name").toLowerCase(Locale.ROOT),
                rs.getObject("id", UUID.class))).list().forEach(e -> brands.put(e.getKey(), e.getValue()));
        Set<String> takenSkus = new HashSet<>(jdbc.sql("""
                        select upper(sku) from product_variants where vendor_id = :v and deleted_at is null
                        union select upper(sku) from products where vendor_id = :v and sku is not null and deleted_at is null""")
                .param("v", vendorId).query(String.class).list());
        Set<String> fileSkus = new HashSet<>();
        Map<String, List<Csv.Row>> byHandle = new LinkedHashMap<>();
        for (Csv.Row row : data) {
            String handle = cell(header, row, "handle");
            if (!HANDLE.matcher(handle).matches()) {
                problems.add(new Problem(row.line(), "handle", "required: letters, digits, '.', '_' or '-', up to 100"));
                continue;
            }
            byHandle.computeIfAbsent(handle.toLowerCase(Locale.ROOT), h -> new ArrayList<>()).add(row);
        }
        if (byHandle.size() > MAX_PRODUCTS) {
            problems.add(new Problem(1, "handle", "at most " + MAX_PRODUCTS + " products per file"));
            return List.of();
        }
        List<Planned> plan = new ArrayList<>();
        for (List<Csv.Row> group : byHandle.values()) {
            Csv.Row first = group.getFirst();
            int line = first.line();
            String handle = cell(header, first, "handle");
            String title = cell(header, first, "title");
            String description = cell(header, first, "description").replace("\\n", "\n");
            if (title.length() < 3 || title.length() > 150 || !SAFE.matcher(title).matches()) {
                problems.add(new Problem(line, "title", "required on the product's first row: 3-150 characters, no < >"));
            }
            if (description.isEmpty()) {
                description = title;
            }
            if (description.length() > 5000 || !MULTILINE.matcher(description).matches()) {
                problems.add(new Problem(line, "description", "at most 5000 characters, no < >"));
            }
            UUID categoryId = categories.resolve(cell(header, first, "category"), line, problems);
            String brandName = cell(header, first, "brand");
            UUID brandId = null;
            if (!brandName.isEmpty()) {
                brandId = brands.get(brandName.toLowerCase(Locale.ROOT));
                if (brandId == null) {
                    problems.add(new Problem(line, "brand", "no active brand named '" + brandName + "'"));
                }
            }
            List<String> images = split(cell(header, first, "images"));
            if (images.size() > 10) {
                problems.add(new Problem(line, "images", "at most 10 images"));
            }
            images.stream().filter(u -> !URL.matcher(u).matches())
                    .forEach(u -> problems.add(new Problem(line, "images", "not an https address: " + abbreviate(u))));
            List<Specification> specs = new ArrayList<>();
            for (String spec : split(cell(header, first, "specifications"))) {
                int colon = spec.indexOf(':');
                String n = colon < 0 ? "" : spec.substring(0, colon).strip();
                String v = colon < 0 ? "" : spec.substring(colon + 1).strip();
                if (n.isEmpty() || v.isEmpty() || n.length() > 60 || v.length() > 200 || !SAFE.matcher(spec).matches()) {
                    problems.add(new Problem(line, "specifications", "write each as 'Name: value', separated by |: " + abbreviate(spec)));
                } else {
                    specs.add(new Specification(n, v));
                }
            }
            if (specs.size() > 30) {
                problems.add(new Problem(line, "specifications", "at most 30"));
            }
            try {
                screen.check(Map.of("title", title, "description", description));
            } catch (BusinessException ex) {
                ex.getFieldErrors().forEach(e -> problems.add(new Problem(line, e.field(), e.message())));
            }
            for (Csv.Row extra : group.subList(1, group.size())) {
                for (String col : List.of("title", "description", "category", "brand", "images", "specifications")) {
                    String value = cell(header, extra, col);
                    if (!value.isEmpty() && !value.equals(cell(header, first, col))) {
                        problems.add(new Problem(extra.line(), col, "product details go on the product's first row only (line " + line + ")"));
                    }
                }
            }
            List<Item> items = new ArrayList<>();
            for (Csv.Row row : group) {
                items.add(item(header, row, takenSkus, fileSkus, problems));
            }
            if (items.size() > ProductService.MAX_VARIANTS) {
                problems.add(new Problem(line, "handle", "a product can have at most " + ProductService.MAX_VARIANTS + " variants"));
            }
            if (items.size() > 1 && items.stream().anyMatch(i -> i.name().isEmpty())) {
                problems.add(new Problem(line, "variant", "a product with several rows needs a variant name on each (e.g. 'Red / L')"));
            }
            Set<String> variantNames = new HashSet<>();
            items.stream().filter(i -> !i.name().isEmpty() && !variantNames.add(i.name().toLowerCase(Locale.ROOT)))
                    .forEach(i -> problems.add(new Problem(i.line(), "variant", "the same variant name appears twice in this product")));
            plan.add(new Planned(handle, line, new ProductCommands.Content(categoryId, title, description, images, specs, brandId), items));
        }
        return plan;
    }

    private Item item(Map<String, Integer> header, Csv.Row row, Set<String> taken, Set<String> inFile, List<Problem> problems) {
        int line = row.line();
        String sku = cell(header, row, "sku");
        if (!SKU.matcher(sku).matches()) {
            problems.add(new Problem(line, "sku", "required: letters, digits, '.', '_' or '-', up to 64"));
        } else if (taken.contains(sku.toUpperCase(Locale.ROOT))) {
            problems.add(new Problem(line, "sku", "already used by one of your products: " + sku));
        } else if (!inFile.add(sku.toUpperCase(Locale.ROOT))) {
            problems.add(new Problem(line, "sku", "appears twice in the file: " + sku));
        }
        String name = cell(header, row, "variant");
        if (name.length() > 80 || !SAFE.matcher(name).matches()) {
            problems.add(new Problem(line, "variant", "at most 80 characters, no < >"));
        }
        BigDecimal price = null;
        try {
            price = new BigDecimal(cell(header, row, "price").replace(",", ""));
            if (price.scale() > 2 || price.compareTo(BigDecimal.ONE) < 0 || price.compareTo(new BigDecimal("10000000")) > 0) {
                problems.add(new Problem(line, "price", "between 1 and 10,000,000 with at most 2 decimals"));
            }
        } catch (NumberFormatException ex) {
            problems.add(new Problem(line, "price", "required: a number such as 1250 or 1250.50"));
        }
        Map<String, Integer> stock = new LinkedHashMap<>();
        for (String part : split(cell(header, row, "stock"))) {
            int colon = part.lastIndexOf(':');
            String code = colon < 0 ? "MAIN" : part.substring(0, colon).strip().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
            String qty = colon < 0 ? part : part.substring(colon + 1).strip();
            try {
                int n = Integer.parseInt(qty);
                if (n < 0 || n > 1_000_000 || !WAREHOUSE.matcher(code).matches()) {
                    throw new NumberFormatException();
                }
                if (n > 0 && stock.merge(code, n, Integer::sum) > 1_000_000) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException ex) {
                problems.add(new Problem(line, "stock", "write 'warehouse:quantity' (its code or name), separated by | (e.g. MAIN:20|Pokhara shop:5): " + abbreviate(part)));
            }
        }
        return new Item(line, sku, name, price, stock);
    }

    private static String cell(Map<String, Integer> header, Csv.Row row, String column) {
        Integer i = header.get(column);
        return i == null || i >= row.fields().size() ? "" : row.fields().get(i).strip();
    }

    private static List<String> split(String value) {
        if (value.isEmpty()) {
            return List.of();
        }
        return java.util.Arrays.stream(value.split("\\|")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private static String abbreviate(String s) {
        return s.length() > 60 ? s.substring(0, 57) + "..." : s;
    }
}
