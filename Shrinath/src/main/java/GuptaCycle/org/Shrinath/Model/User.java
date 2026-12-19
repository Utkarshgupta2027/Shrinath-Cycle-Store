package GuptaCycle.org.Shrinath.Model;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "users")
@Data
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @Column(nullable = false, unique = true)
    private String phoneNumber;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @lombok.ToString.Exclude
    @lombok.EqualsAndHashCode.Exclude
    @ElementCollection
    @CollectionTable(name = "account_preferences", joinColumns = @JoinColumn(name = "user_id"))
    @MapKeyColumn(name = "preference_name")
    @Column(name = "preference_value")
    private java.util.Map<String, String> preferences = new java.util.HashMap<>();

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(unique = true)
    private String googleSubject;

    @com.fasterxml.jackson.annotation.JsonIgnore
    private Boolean loginOtp;

    private boolean verified = false;

    /** Transient — carries the email verification OTP during registration only. Never stored in DB. */
    @Transient
    private String otp;
}