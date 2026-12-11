package com.multivendor.marketplace.order.address;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/** A saved delivery address. Orders copy it, so changing it never changes a placed order (guide 6.2). */
@Entity
// Deleting sets deleted_at; every JPA read skips deleted rows.
@org.hibernate.annotations.SoftDelete(strategy = org.hibernate.annotations.SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
@Table(name = "addresses")
public class Address extends BaseEntity {

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "label", length = 40)
    private String label;

    @Column(name = "recipient_name", nullable = false, length = 120)
    private String recipientName;

    @Column(name = "phone", nullable = false, length = 16)
    private String phone;

    @Column(name = "province", nullable = false, length = 40)
    private String province;

    @Column(name = "district", nullable = false, length = 60)
    private String district;

    @Column(name = "city", nullable = false, length = 80)
    private String city;

    @Column(name = "area", nullable = false, length = 200)
    private String area;

    @Column(name = "landmark", length = 200)
    private String landmark;

    @Column(name = "latitude", precision = 9, scale = 6)
    private java.math.BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private java.math.BigDecimal longitude;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAddress;

    protected Address() {
    }

    public Address(UUID customerId, Details details) {
        this.customerId = customerId;
        update(details);
    }

    public void update(Details d) {
        this.label = d.label();
        this.recipientName = d.recipientName();
        this.phone = d.phone();
        this.province = d.province();
        this.district = d.district();
        this.city = d.city();
        this.area = d.area();
        this.landmark = d.landmark();
        boolean pinned = d.latitude() != null && d.longitude() != null;
        this.latitude = pinned ? d.latitude() : null;
        this.longitude = pinned ? d.longitude() : null;
    }

    public java.math.BigDecimal getLatitude() {
        return latitude;
    }

    public java.math.BigDecimal getLongitude() {
        return longitude;
    }

    /** Null unless the customer put this address on the map. */
    public com.multivendor.marketplace.order.delivery.GeoPoint location() {
        return com.multivendor.marketplace.order.delivery.GeoPoint.of(latitude, longitude);
    }

    /** Before the address is removed, so the next one can become the default. */
    public void clearDefault() {
        this.defaultAddress = false;
    }

    void setDefault(boolean value) {
        this.defaultAddress = value;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getLabel() {
        return label;
    }

    public String getRecipientName() {
        return recipientName;
    }

    public String getPhone() {
        return phone;
    }

    public String getProvince() {
        return province;
    }

    public String getDistrict() {
        return district;
    }

    public String getCity() {
        return city;
    }

    public String getArea() {
        return area;
    }

    public String getLandmark() {
        return landmark;
    }

    public boolean isDefaultAddress() {
        return defaultAddress;
    }

    /** latitude and longitude: the pin on the map, both or neither. */
    public record Details(String label, String recipientName, String phone, String province, String district, String city,
                          String area, String landmark, java.math.BigDecimal latitude, java.math.BigDecimal longitude) {
    }
}
