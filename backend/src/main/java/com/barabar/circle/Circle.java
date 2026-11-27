package com.barabar.circle;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Set;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "circles")
public class Circle {

    /** The fixed set of seal icons a circle can use (docs/API_SPECIFICATION.md section 4). */
    public static final Set<String> ICONS = Set.of("sun", "home", "plate", "plane", "heart", "spark", "cart", "ticket");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 200)
    private String description;

    @Column(nullable = false, length = 20)
    private String icon;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false)
    private boolean simplifyDebts;

    @Column(nullable = false)
    private Long createdByUserId;

    /** Incremented on every change, so two people editing at once cannot silently overwrite each other. */
    @Version
    @Column(nullable = false)
    private int version;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant deletedAt;

    protected Circle() {
    }

    public Circle(String name, String description, String icon, Long createdByUserId, Instant now) {
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.currency = "INR";
        this.simplifyDebts = true;
        this.createdByUserId = createdByUserId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getIcon() {
        return icon;
    }

    public String getCurrency() {
        return currency;
    }

    public boolean isSimplifyDebts() {
        return simplifyDebts;
    }

    public int getVersion() {
        return version;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void update(String name, String description, String icon, boolean simplifyDebts, Instant now) {
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.simplifyDebts = simplifyDebts;
        this.updatedAt = now;
    }

    public void softDelete(Instant now) {
        this.deletedAt = now;
        this.updatedAt = now;
    }
}
