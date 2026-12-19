package GuptaCycle.org.Shrinath.Model;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

@Entity
@Table(name = "products")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    private String name;

    @Column(name = "description")
    private String desc;

    private String brand;

    private BigDecimal price;

    private String category;

    // 🔥 PUT IT HERE (above releaseDate field)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy")
    private Date releaseDate;

    private boolean available;

    private int quantity;

    @Version
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(columnDefinition = "bigint default 0", nullable = false)
    private long version;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "product_variants", joinColumns = @JoinColumn(name = "product_id"))
    @MapKeyColumn(name = "variant_label", length = 100)
    @Column(name = "stock", nullable = false)
    private java.util.Map<String, Integer> variants = new java.util.HashMap<>();

    public void syncStock() {
        if (variants == null) throw new IllegalArgumentException("Invalid variants");
        if (variants.isEmpty()) return;
        long total = 0;
        var labels = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (java.util.Map.Entry<String, Integer> entry : variants.entrySet()) {
            String label = entry.getKey();
            Integer stock = entry.getValue();
            if (label == null || label.isBlank() || !label.equals(label.strip()) || label.length() > 100
                    || !labels.add(label) || stock == null || stock < 0) {
                throw new IllegalArgumentException("Invalid variant label or quantity");
            }
            total += stock;
        }
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Stock exceeds limit");
        quantity = (int) total;
    }

    public int stockFor(String variant) {
        if (variant == null && variants.isEmpty()) return quantity;
        if (variant == null || !variants.containsKey(variant))
            throw new IllegalArgumentException("Select a valid product variant");
        return variants.get(variant);
    }

    private String imgName;
    private String imgType;

    @Lob
    @Column(name = "image_data", columnDefinition = "LONGBLOB")
    private byte[] imgData;
}