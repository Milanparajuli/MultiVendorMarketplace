package com.multivendor.marketplace.catalog.category;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.product.Slugs;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private static final UUID NONE = new UUID(0, 0);

    private final CategoryRepository categories;
    private final AuditTrail audit;
    private final com.multivendor.marketplace.catalog.commission.CommissionBounds commissionBounds;

    @Transactional
    public Category create(UUID parentId, String name, int commissionRateBps, int returnWindowDays) {
        commissionBounds.require(commissionRateBps);
        Category parent = parentId == null ? null : find(parentId);
        if (parent != null && parent.getDepth() >= Category.MAX_DEPTH) {
            throw new BusinessException(CatalogErrorCode.CATEGORY_TOO_DEEP);
        }
        String cleanName = name.strip();
        if (categories.siblingNameTaken(parentId, cleanName, NONE)) {
            throw new BusinessException(CatalogErrorCode.CATEGORY_NAME_TAKEN);
        }
        String base = Slugs.of(parent == null ? cleanName : parent.getSlug() + " " + cleanName);
        String slug = base;
        for (int i = 2; categories.existsBySlug(slug); i++) {
            slug = base + "-" + i;
        }
        Category category = categories.save(new Category(parent, cleanName, slug, Slugs.of(cleanName), commissionRateBps, returnWindowDays));
        audit.record("CATEGORY_CREATED", "CATEGORY", category.getId(), Map.of("path", category.getPath(),
                "commissionRateBps", commissionRateBps, "returnWindowDays", returnWindowDays));
        return category;
    }

    @Transactional
    public Category update(UUID id, String name, int commissionRateBps, int returnWindowDays, boolean active) {
        Category category = find(id);
        if (commissionRateBps != category.getCommissionRateBps()) {   // an unchanged rate stays even if the range narrowed
            commissionBounds.require(commissionRateBps);
        }
        String cleanName = name.strip();
        if (categories.siblingNameTaken(category.getParentId(), cleanName, id)) {
            throw new BusinessException(CatalogErrorCode.CATEGORY_NAME_TAKEN);
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("fromCommissionRateBps", category.getCommissionRateBps());
        details.put("toCommissionRateBps", commissionRateBps);
        details.put("fromReturnWindowDays", category.getReturnWindowDays());
        details.put("toReturnWindowDays", returnWindowDays);
        details.put("active", active);
        category.update(cleanName, commissionRateBps, returnWindowDays, active);
        audit.record("CATEGORY_UPDATED", "CATEGORY", id, details);
        return category;
    }

    @Transactional(readOnly = true)
    public List<Category> list(boolean includeInactive) {
        return includeInactive ? categories.findAllByOrderByPathAsc() : categories.findByActiveTrueOrderByPathAsc();
    }

    /** A category that new products may be listed in. */
    @Transactional(readOnly = true)
    public Category requireListable(UUID id) {
        Category category = categories.findById(id).orElseThrow(() -> new BusinessException(CatalogErrorCode.CATEGORY_NOT_FOUND));
        if (!category.isActive()) {
            throw new BusinessException(CatalogErrorCode.CATEGORY_INACTIVE);
        }
        return category;
    }

    private Category find(UUID id) {
        return categories.findById(id).orElseThrow(() -> new BusinessException(CatalogErrorCode.CATEGORY_NOT_FOUND));
    }
}
