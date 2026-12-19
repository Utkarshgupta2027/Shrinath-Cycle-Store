package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.DTO.AdminUserSummaryResponse;
import GuptaCycle.org.Shrinath.DTO.PasswordChangeRequest;
import GuptaCycle.org.Shrinath.DTO.UserAccountResponse;
import GuptaCycle.org.Shrinath.DTO.UserProfileUpdateRequest;
import GuptaCycle.org.Shrinath.Model.User;
import GuptaCycle.org.Shrinath.Repository.CartRepository;
import GuptaCycle.org.Shrinath.Repository.CouponRepository;
import GuptaCycle.org.Shrinath.Repository.RestockSubscriptionRepository;
import GuptaCycle.org.Shrinath.Repository.ReviewRepository;
import GuptaCycle.org.Shrinath.Repository.UserAddressRepository;
import GuptaCycle.org.Shrinath.Repository.UserRepository;
import GuptaCycle.org.Shrinath.Repository.WishlistRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.annotation.PostConstruct;

import java.util.Comparator;
import java.util.List;

@Service
public class AuthService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BCryptPasswordEncoder passwordEncoder;

    @Autowired
    private GuptaCycle.org.Shrinath.Repository.LoginSessionRepository sessions;

    @Autowired
    private WishlistRepository wishlistRepository;

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private UserAddressRepository userAddressRepository;

    @Autowired
    private RestockSubscriptionRepository restockSubscriptionRepository;

    @Autowired
    private CouponRepository couponRepository;

    @Autowired
    private EmailService emailService;

    @Autowired
    private OtpService otpService;

    @Autowired
    private CouponService couponService;

    @Value("${app.admin.phone-number}")
    private String adminPhoneNumber;

    @Value("${app.admin.email:gutkarsh702@gmail.com}")
    private String adminEmail;

    @Value("${app.admin.password:}")
    private String adminPassword;

    @PostConstruct
    public void initAdminUser() {
        String configuredAdminEmail = normalize(adminEmail).toLowerCase();
        String configuredAdminPhone = normalize(adminPhoneNumber);
        String configuredAdminPassword = normalize(adminPassword);

        if (configuredAdminEmail.isEmpty() || configuredAdminPhone.isEmpty()) {
            System.out.println("Admin user initialization skipped. ADMIN_EMAIL and ADMIN_PHONE_NUMBER are required.");
            return;
        }

        User existingAdminByEmail = userRepository.findByEmail(configuredAdminEmail).orElse(null);
        User existingAdminByPhone = userRepository.findByPhoneNumber(configuredAdminPhone).orElse(null);
        User admin = existingAdminByPhone != null ? existingAdminByPhone : existingAdminByEmail;

        if (admin == null) {
            admin = new User();
            admin.setName("Utkarsh Gupta");
            admin.setEmail(configuredAdminEmail);
            admin.setPhoneNumber(configuredAdminPhone);
            admin.setPassword(passwordEncoder.encode(
                    configuredAdminPassword.isEmpty() ? "change-this-admin-password" : configuredAdminPassword
            ));
            admin.setVerified(true);
            userRepository.save(admin);
            System.out.println("Admin user initialized successfully.");
            return;
        }

        boolean changed = false;
        boolean emailBelongsToAnotherUser = existingAdminByEmail != null
                && !existingAdminByEmail.getId().equals(admin.getId());

        if (!emailBelongsToAnotherUser && !configuredAdminEmail.equals(normalize(admin.getEmail()).toLowerCase())) {
            admin.setEmail(configuredAdminEmail);
            changed = true;
        } else if (emailBelongsToAnotherUser) {
            System.out.println("Admin email belongs to another user; keeping existing email on admin phone account.");
        }
        if (!configuredAdminPhone.equals(normalize(admin.getPhoneNumber()))) {
            admin.setPhoneNumber(configuredAdminPhone);
            changed = true;
        }
        if (!configuredAdminPassword.isEmpty() && !passwordEncoder.matches(configuredAdminPassword, admin.getPassword())) {
            admin.setPassword(passwordEncoder.encode(configuredAdminPassword));
            changed = true;
        }
        if (!admin.isVerified()) {
            admin.setVerified(true);
            changed = true;
        }

        if (changed) {
            userRepository.save(admin);
            System.out.println("Admin user synchronized successfully.");
        } else {
            System.out.println("Admin user already exists.");
        }
    }

    /**
     * Step 1 of registration: send a 6-digit OTP to the given email.
     * Validates that the email is not already registered before sending.
     */
    public void sendRegistrationOtp(String email) {
        String normalizedEmail = normalize(email).toLowerCase();
        if (normalizedEmail.isEmpty()) {
            throw new RuntimeException("Email is required.");
        }
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new RuntimeException("Email already registered!");
        }
        String otp = otpService.generateOtp(normalizedEmail);
        try {
            emailService.sendRegistrationOtpEmail(normalizedEmail, otp);
        } catch (Exception e) {
            // OTP was stored — remove it since we could not deliver it
            otpService.clearOtp(normalizedEmail);
            System.err.println("SMTP error sending registration OTP to " + normalizedEmail + ": " + e.getMessage());
            throw new RuntimeException("Failed to send verification email. Please check that the email address is correct and try again.");
        }
    }

    /**
     * Step 2 of registration: verify OTP then create the account.
     * The 'otp' field on the User object carries the verification code.
     */
    public User registerUser(User user) {
        if (user == null) {
            throw new RuntimeException("User details are required.");
        }

        String name = normalize(user.getName());
        String email = normalize(user.getEmail()).toLowerCase();
        String phoneNumber = normalize(user.getPhoneNumber());
        String password = user.getPassword() == null ? "" : user.getPassword().trim();
        String otp = user.getOtp() == null ? "" : user.getOtp().trim();

        if (name.isEmpty() || email.isEmpty() || phoneNumber.isEmpty() || password.isEmpty()) {
            throw new RuntimeException("Name, email, phone number and password are required.");
        }

        if (otp.isEmpty()) {
            throw new RuntimeException("Email verification OTP is required.");
        }

        if (!otpService.verifyOtp(email, otp)) {
            throw new RuntimeException("Invalid or expired OTP. Please request a new one.");
        }

        if (userRepository.findByPhoneNumber(phoneNumber).isPresent()) {
            throw new RuntimeException("Phone number already registered!");
        }

        if (userRepository.findByEmail(email).isPresent()) {
            throw new RuntimeException("Email already registered!");
        }

        user.setName(name);
        user.setEmail(email);
        user.setPhoneNumber(phoneNumber);
        user.setPassword(passwordEncoder.encode(password));
        user.setVerified(true);

        User savedUser = userRepository.save(user);
        emailService.sendWelcomeEmail(savedUser.getEmail(), savedUser.getName());
        // Auto-generate personal referral coupon for the new user
        try {
            couponService.generateReferralCoupon(savedUser.getId());
        } catch (Exception e) {
            System.err.println("Failed to generate referral coupon for user " + savedUser.getId() + ": " + e.getMessage());
        }
        return savedUser;
    }

    public User authenticate(String identifier, String password) {
        String normalizedIdentifier = normalize(identifier);
        String rawPassword = password == null ? "" : password;

        if (normalizedIdentifier.isEmpty() || rawPassword.trim().isEmpty()) {
            return null;
        }

        User user = normalizedIdentifier.contains("@")
                ? userRepository.findByEmail(normalizedIdentifier.toLowerCase()).orElse(null)
                : userRepository.findByPhoneNumber(normalizedIdentifier).orElse(null);

        if (user != null && passwordEncoder.matches(rawPassword, user.getPassword())) {
            return user;
        }

        if (isConfiguredAdminIdentifier(normalizedIdentifier) && rawPassword.equals(normalize(adminPassword))) {
            User admin = userRepository.findByPhoneNumber(normalize(adminPhoneNumber))
                    .or(() -> userRepository.findByEmail(normalize(adminEmail).toLowerCase()))
                    .orElseGet(() -> {
                        User newAdmin = new User();
                        newAdmin.setName("Utkarsh Gupta");
                        newAdmin.setEmail(normalize(adminEmail).toLowerCase());
                        newAdmin.setPhoneNumber(normalize(adminPhoneNumber));
                        newAdmin.setVerified(true);
                        return newAdmin;
                    });

            admin.setPassword(passwordEncoder.encode(rawPassword));
            admin.setPhoneNumber(normalize(adminPhoneNumber));
            if (normalize(admin.getEmail()).isEmpty()) {
                admin.setEmail(normalize(adminEmail).toLowerCase());
            }
            admin.setVerified(true);
            return userRepository.save(admin);
        }

        return null;
    }

    public String getRoleForPhoneNumber(String phoneNumber) {
        return isAdminPhoneNumber(phoneNumber) ? "ADMIN" : "CUSTOMER";
    }

    public boolean isAdminPhoneNumber(String phoneNumber) {
        return normalize(phoneNumber).equals(normalize(adminPhoneNumber));
    }

    private boolean isConfiguredAdminIdentifier(String identifier) {
        String normalizedIdentifier = normalize(identifier);
        return normalizedIdentifier.equals(normalize(adminPhoneNumber))
                || normalizedIdentifier.equalsIgnoreCase(normalize(adminEmail));
    }

    public User findByPhoneNumber(String phoneNumber) {
        return userRepository.findByPhoneNumber(normalize(phoneNumber))
                .orElseThrow(() -> new RuntimeException("User not found."));
    }

    public Long getUserIdForPhoneNumber(String phoneNumber) {
        return findByPhoneNumber(phoneNumber).getId();
    }

    public UserAccountResponse getAccountSummary(String phoneNumber) {
        return toUserAccountResponse(findByPhoneNumber(phoneNumber));
    }

    public UserAccountResponse updateAccount(String currentPhoneNumber, UserProfileUpdateRequest request) {
        User user = findByPhoneNumber(currentPhoneNumber);

        String name = normalize(request.getName());
        String email = normalize(request.getEmail()).toLowerCase();
        String phoneNumber = normalize(request.getPhoneNumber());

        if (name.isEmpty() || email.isEmpty() || phoneNumber.isEmpty()) {
            throw new IllegalArgumentException("Name, email and phone number are required.");
        }

        userRepository.findByEmail(email)
                .filter(existing -> !existing.getId().equals(user.getId()))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Email already registered!");
                });

        userRepository.findByPhoneNumber(phoneNumber)
                .filter(existing -> !existing.getId().equals(user.getId()))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Phone number already registered!");
                });

        if (!email.equalsIgnoreCase(user.getEmail())) {
            if (Boolean.TRUE.equals(user.getLoginOtp()) || user.getGoogleSubject() != null)
                throw new IllegalArgumentException("Disable login OTP and unlink Google before changing your email.");
            user.setVerified(false);
        }
        user.setName(name);
        user.setEmail(email);
        user.setPhoneNumber(phoneNumber);

        return toUserAccountResponse(userRepository.save(user));
    }

    public void changePassword(String phoneNumber, PasswordChangeRequest request) {
        User user = findByPhoneNumber(phoneNumber);

        String currentPassword = request.getCurrentPassword() == null ? "" : request.getCurrentPassword();
        String newPassword = request.getNewPassword() == null ? "" : request.getNewPassword().trim();

        if (currentPassword.trim().isEmpty() || newPassword.isEmpty()) {
            throw new IllegalArgumentException("Current password and new password are required.");
        }

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }

        if (newPassword.length() < 6) {
            throw new IllegalArgumentException("New password must be at least 6 characters long.");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    @Transactional
    public void deleteAccount(String phoneNumber) {
        User user = findByPhoneNumber(phoneNumber);

        sessions.deleteByUserId(user.getId());
        // 1. Delete wishlist items (JPA @ManyToOne FK on user)
        wishlistRepository.deleteByUser(user);

        // 2. Delete reviews (JPA @ManyToOne(optional=false) FK on user — the critical blocker)
        reviewRepository.deleteByUser(user);

        // 3. Delete cart
        cartRepository.deleteByUserId(user.getId());

        // 4. Delete saved addresses
        userAddressRepository.deleteAll(
                userAddressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(user.getId()));

        // 5. Delete restock subscriptions
        restockSubscriptionRepository.deleteByUserId(user.getId());

        // 6. Delete personal coupons (REFERRAL / FIRST_ORDER) owned by this user
        couponRepository.deleteByOwnedByUserId(user.getId());

        // 7. Finally delete the user record
        userRepository.delete(user);
    }

    public void generatePasswordResetOtp(String email) {
        String normalizedEmail = normalize(email).toLowerCase();
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new RuntimeException("User with this email not found."));

        String otp = otpService.generateOtp(normalizedEmail);
        try {
            emailService.sendPasswordResetOtpEmail(normalizedEmail, otp);
        } catch (Exception e) {
            otpService.clearOtp(normalizedEmail);
            System.err.println("SMTP error sending password reset OTP to " + normalizedEmail + ": " + e.getMessage());
            throw new RuntimeException("Failed to send reset email. Please try again later.");
        }
    }

    public void resetPasswordWithOtp(String email, String otp, String newPassword) {
        String normalizedEmail = normalize(email).toLowerCase();
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new RuntimeException("User with this email not found."));

        if (!otpService.verifyOtp(normalizedEmail, otp)) {
            throw new RuntimeException("Invalid or expired OTP.");
        }

        if (newPassword == null || newPassword.trim().length() < 6) {
            throw new IllegalArgumentException("New password must be at least 6 characters long.");
        }

        user.setPassword(passwordEncoder.encode(newPassword.trim()));
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public List<AdminUserSummaryResponse> getRegisteredUsers() {
        return userRepository.findAll().stream()
                .filter(user -> !"false".equals(user.getPreferences().get("profileVisible")))
                .sorted(Comparator.comparing(User::getId))
                .map(user -> new AdminUserSummaryResponse(
                        user.getId(),
                        user.getName(),
                        user.getEmail(),
                        user.getPhoneNumber(),
                        user.isVerified(),
                        isAdminPhoneNumber(user.getPhoneNumber()) ? "ADMIN" : "CUSTOMER"
                ))
                .toList();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private UserAccountResponse toUserAccountResponse(User user) {
        return new UserAccountResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.isVerified(),
                isAdminPhoneNumber(user.getPhoneNumber()) ? "ADMIN" : "CUSTOMER"
        );
    }
}
