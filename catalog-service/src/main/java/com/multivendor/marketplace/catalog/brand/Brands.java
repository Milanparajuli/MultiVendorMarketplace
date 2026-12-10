package com.multivendor.marketplace.catalog.brand;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.product.Slugs;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The marketplace's brands. Admins keep the list; stores pick one per product; customers browse by it. */
@Component
public class Brands {

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public Brands(JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    /** productCount: active products of active stores. */
    public record Brand(UUID id, String name, String slug, String logoUrl, boolean featured, boolean active, long productCount,
                        long version) {
    }

    private static final String SELECT = """
            select b.id, b.name, b.slug, b.logo_url, b.featured, b.active, b.version,
                   (select count(*) from products p join vendor_states vs on vs.vendor_id = p.vendor_id
                     where p.brand_id = b.id and p.status = 'ACTIVE' and vs.status = 'ACTIVE') as product_count
            from brands b""";

    @Transactional(readOnly = true)
    public List<Brand> list(boolean includeInactive) {
        return jdbc.sql(SELECT + (includeInactive ? "" : " where b.active") + " order by b.featured desc, lower(b.name) limit 500")
                .query(Brand.class).list();
    }

    @Transactional(readOnly = true)
    public Brand bySlug(String slug) {
        return jdbc.sql(SELECT + " where b.slug = :s and b.active").param("s", slug).query(Brand.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.BRAND_NOT_FOUND));
    }

    /** Products may only name an active brand. */
    public void requireUsable(UUID brandId) {
        Boolean active = jdbc.sql("select active from brands where id = :id").param("id", brandId).query(Boolean.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.BRAND_NOT_FOUND));
        if (!active) {
            throw new BusinessException(CatalogErrorCode.BRAND_NOT_FOUND);
        }
    }

    @Transactional
    public Brand create(String name, String logoUrl, boolean featured) {
        UUID id = UuidV7.generate();
        Timestamp now = Timestamp.from(clock.instant());
        String slug = Slugs.of(name);
        if (slug.isEmpty() || jdbc.sql("select count(*) from brands where slug = :s").param("s", slug).query(Long.class).single() > 0) {
            slug = (slug.isEmpty() ? "brand" : slug) + "-" + id.toString().substring(32);
        }
        try {
            jdbc.sql("""
                            insert into brands (id, name, slug, logo_url, featured, created_at, updated_at)
                            values (:id, :name, :slug, :logo, :featured, :now, :now)""")
                    .param("id", id).param("name", name).param("slug", slug).param("logo", logoUrl).param("featured", featured)
                    .param("now", now).update();
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(CatalogErrorCode.BRAND_NAME_TAKEN);
        }
        audit.record("BRAND_CREATED", "BRAND", id, Map.of("name", name));
        return get(id);
    }

    @Transactional
    public Brand update(UUID id, String name, String logoUrl, boolean featured, boolean active, long expectedVersion) {
        int changed;
        try {
            changed = jdbc.sql("""
                            update brands set name = :name, logo_url = :logo, featured = :featured, active = :active,
                                   updated_at = :now, version = version + 1
                            where id = :id and version = :version""")
                    .param("id", id).param("name", name).param("logo", logoUrl).param("featured", featured).param("active", active)
                    .param("now", Timestamp.from(clock.instant())).param("version", expectedVersion).update();
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(CatalogErrorCode.BRAND_NAME_TAKEN);
        }
        if (changed == 0) {
            get(id);
            throw new BusinessException(com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.CONCURRENT_MODIFICATION);
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", name);
        details.put("active", active);
        details.put("featured", featured);
        audit.record("BRAND_UPDATED", "BRAND", id, details);
        return get(id);
    }

    private Brand get(UUID id) {
        return jdbc.sql(SELECT + " where b.id = :id").param("id", id).query(Brand.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.BRAND_NOT_FOUND));
    }

}
