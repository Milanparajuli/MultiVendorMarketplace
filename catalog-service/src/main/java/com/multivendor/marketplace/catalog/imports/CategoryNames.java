package com.multivendor.marketplace.catalog.imports;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Finds a category by what a person writes: the full path of names ("Fashion > Accessories"), or just the
 * category's own name when only one active category has it. Case does not matter.
 */
final class CategoryNames {

    record Node(UUID id, UUID parentId, String name, boolean active) {
    }

    private final Map<String, UUID> byPath = new HashMap<>();
    private final Map<String, List<UUID>> byName = new HashMap<>();

    CategoryNames(List<Node> nodes) {
        Map<UUID, Node> byId = new HashMap<>();
        nodes.forEach(n -> byId.put(n.id(), n));
        for (Node n : nodes) {
            if (!n.active()) {
                continue;
            }
            List<String> names = new ArrayList<>();
            Node at = n;
            while (at != null && names.size() < 5) {
                names.addFirst(key(at.name()));
                at = at.parentId() == null ? null : byId.get(at.parentId());
            }
            byPath.put(String.join(">", names), n.id());
            byName.computeIfAbsent(key(n.name()), k -> new ArrayList<>()).add(n.id());
        }
    }

    UUID resolve(String written, int line, List<ProductImport.Problem> problems) {
        if (written.isEmpty()) {
            problems.add(new ProductImport.Problem(line, "category", "required on the product's first row, e.g. 'Fashion > Accessories'"));
            return null;
        }
        String[] parts = written.split(">");
        if (parts.length > 1) {
            List<String> keys = new ArrayList<>();
            for (String p : parts) {
                keys.add(key(p));
            }
            UUID id = byPath.get(String.join(">", keys));
            if (id == null) {
                problems.add(new ProductImport.Problem(line, "category", "no active category at '" + written + "'"));
            }
            return id;
        }
        List<UUID> matches = byName.getOrDefault(key(written), List.of());
        if (matches.size() == 1) {
            return matches.getFirst();
        }
        problems.add(new ProductImport.Problem(line, "category", matches.isEmpty()
                ? "no active category named '" + written + "'"
                : "several categories are named '" + written + "'; write the full path, e.g. 'Parent > " + written.strip() + "'"));
        return null;
    }

    private static String key(String name) {
        return name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
