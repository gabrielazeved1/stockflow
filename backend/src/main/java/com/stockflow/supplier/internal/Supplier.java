package com.stockflow.supplier.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "suppliers")
public class Supplier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "legal_name")
    private String legalName;

    @Column(name = "contact_name")
    private String contactName;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 14)
    private String cnpj;

    private String email;

    private String phone;

    private String street;

    private String number;

    private String complement;

    private String district;

    private String city;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 2)
    private String state;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "zip_code", length = 8)
    private String zipCode;

    private boolean active;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Version
    private long version;

    protected Supplier() {
    }

    Supplier(SupplierRequest data) {
        edit(data);
        this.active = true;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    void edit(SupplierRequest data) {
        this.legalName = data.legalName();
        this.contactName = data.contactName();
        this.cnpj = data.cnpj();
        this.email = data.email();
        this.phone = data.phone();
        this.street = data.address().street();
        this.number = data.address().number();
        this.complement = data.address().complement();
        this.district = data.address().district();
        this.city = data.address().city();
        this.state = data.address().state();
        this.zipCode = data.address().zipCode();
    }

    void activate() {
        this.active = true;
    }

    void deactivate() {
        this.active = false;
    }

    public Long getId() {
        return id;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getContactName() {
        return contactName;
    }

    public String getCnpj() {
        return cnpj;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getStreet() {
        return street;
    }

    public String getNumber() {
        return number;
    }

    public String getComplement() {
        return complement;
    }

    public String getDistrict() {
        return district;
    }

    public String getCity() {
        return city;
    }

    public String getState() {
        return state;
    }

    public String getZipCode() {
        return zipCode;
    }

    public boolean isActive() {
        return active;
    }

    public long getVersion() {
        return version;
    }
}
