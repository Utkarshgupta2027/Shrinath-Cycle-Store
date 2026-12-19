package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.Model.Order;
import GuptaCycle.org.Shrinath.Model.OrderItem;
import GuptaCycle.org.Shrinath.Model.Product;
import GuptaCycle.org.Shrinath.Model.CartItem;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Service
public class EmailService {

    @Autowired
    private InvoiceService invoiceService;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Value("${app.mail.from-name:Shrinath Cycle Store}")
    private String fromName;

    // Brevo HTTP API key — used for critical OTP emails (SMTP is blocked on Render)
    @Value("${brevo.api.key:}")
    private String brevoApiKey;

    // Verified sender email registered in Brevo Senders dashboard
    @Value("${brevo.sender.email:${spring.mail.username:noreply@shrinathcyclestore.com}}")
    private String brevoSenderEmail;

    private static final String BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";

    @Async
    public void sendWelcomeEmail(String toEmail, String name) {
        try {
            String subject = "Welcome to Shrinath Cycle Store!";
            String text = "Hi " + name + ",\n\nWelcome to Shrinath Cycle Store! We're excited to have you on board.\n\nBest regards,\nThe Shrinath Cycle Store Team";
            sendViaBrevoApi(toEmail, subject, text, null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send welcome email to " + toEmail + ": " + e.getMessage());
        }
    }

    /**
     * Sends registration OTP via Brevo HTTP API.
     * SMTP (port 465/587) is blocked by Render free tier — HTTP API on port 443 is not.
     * NOT @Async so failures propagate back to the caller.
     */
    public void sendLoginCode(String email, String code, String purpose) {
        sendViaBrevoApi(email, "Shrinath Cycle Store verification",
                "Your code to " + purpose + " is " + code + ". It expires in 5 minutes. Do not share it.");
    }

    public void sendRegistrationOtpEmail(String toEmail, String otp) {
        String subject = "Verify Your Email \u2014 Shrinath Cycle Store";
        String text =
            "Hello,\n\n" +
            "Thank you for signing up at Shrinath Cycle Store!\n\n" +
            "Your email verification OTP is:\n\n" +
            "  " + otp + "\n\n" +
            "This OTP is valid for 5 minutes. Please do not share it with anyone.\n\n" +
            "If you did not request this, you can safely ignore this email.\n\n" +
            "Best regards,\n" +
            fromName;
        sendViaBrevoApi(toEmail, subject, text);
    }

    /**
     * Sends password reset OTP via Brevo HTTP API.
     * NOT @Async so failures propagate back to the API caller.
     */
    public void sendPasswordResetOtpEmail(String toEmail, String otp) {
        String subject = "Password Reset OTP - Shrinath Cycle Store";
        String text =
            "Hello,\n\nYou have requested to reset your password. " +
            "Please use the following OTP to reset it:\n\n" + otp +
            "\n\nThis OTP is valid for 5 minutes.\n\n" +
            "If you did not request a password reset, please ignore this email.";
        sendViaBrevoApi(toEmail, subject, text);
    }

    /**
     * Sends an email via Brevo's transactional HTTP API (port 443).
     * This bypasses SMTP entirely — works on Render free tier.
     *
     * @throws RuntimeException if the API key is missing or the call fails
     */
    private void sendViaBrevoApi(String toEmail, String subject, String textContent) {
        sendViaBrevoApi(toEmail, subject, textContent, null, null, null);
    }

    private void sendViaBrevoApi(String toEmail, String subject, String textContent, String htmlContent, String replyToEmail, List<Map<String, Object>> attachments) {
        if (brevoApiKey == null || brevoApiKey.isBlank()) {
            throw new RuntimeException(
                "Brevo API key (BREVO_API_KEY) is not configured. " +
                "Set it in Render environment variables.");
        }

        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("api-key", brevoApiKey);

        Map<String, Object> sender = new HashMap<>();
        sender.put("name", fromName);
        sender.put("email", brevoSenderEmail);

        Map<String, String> recipient = new HashMap<>();
        recipient.put("email", toEmail);

        Map<String, Object> body = new HashMap<>();
        body.put("sender", sender);
        body.put("to", List.of(recipient));
        body.put("subject", subject);
        if (textContent != null) {
            body.put("textContent", textContent);
        }
        if (htmlContent != null) {
            body.put("htmlContent", htmlContent);
        }
        if (replyToEmail != null && !replyToEmail.isBlank()) {
            Map<String, String> replyTo = new HashMap<>();
            replyTo.put("email", replyToEmail);
            body.put("replyTo", replyTo);
        }
        if (attachments != null && !attachments.isEmpty()) {
            body.put("attachment", attachments);
        }

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
        try {
            restTemplate.postForObject(BREVO_API_URL, request, String.class);
        } catch (Exception e) {
            System.err.println("Failed to send Brevo HTTP email to " + toEmail + ": " + e.getMessage());
            throw new RuntimeException("Brevo API send failed: " + e.getMessage(), e);
        }
    }

    @Async
    public void sendOrderConfirmationEmail(String toEmail, Order order) {
        try {
            String subject = "Order Confirmed ✅ — Order #" + order.getId() + " | Shrinath Cycle Store";

            String html = buildOrderEmailHtml(
                "Thank you for your order!",
                "Your order has been placed successfully. We will notify you once it ships.",
                order,
                "Order Details",
                "<tr><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment Method</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getPaymentMethod()) + "</td></tr>"
                    + "<tr style='background:#f9fafb;'><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment Status</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getPaymentStatus()) + "</td></tr>",
                "Your GST Tax Invoice is attached as a PDF. We will notify you once your order is shipped."
            );

            List<Map<String, Object>> attachments = null;
            try {
                byte[] pdfBytes = invoiceService.generateInvoice(order);
                if (pdfBytes != null && pdfBytes.length > 0) {
                    String base64Content = java.util.Base64.getEncoder().encodeToString(pdfBytes);
                    Map<String, Object> attachment = new HashMap<>();
                    attachment.put("name", "invoice-" + order.getId() + ".pdf");
                    attachment.put("content", base64Content);
                    attachments = List.of(attachment);
                }
            } catch (Exception ex) {
                System.err.println("Could not generate invoice attachment for order " + order.getId() + ": " + ex.getMessage());
            }

            sendViaBrevoApi(toEmail, subject, null, html, null, attachments);
        } catch (Exception e) {
            System.err.println("Failed to send order confirmation email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendShippingUpdateEmail(String toEmail, Order order, String status) {
        try {
            String subject = "Order Update - Shrinath Cycle Store";
            
            String productNames = order.getItems() != null && !order.getItems().isEmpty() 
                ? order.getItems().stream().map(item -> item.getName()).collect(java.util.stream.Collectors.joining(", ")) 
                : "items";
            
            StringBuilder text = new StringBuilder();
            text.append("Hello,\n\nYour order for ").append(productNames).append(" status has been updated to: ").append(status).append(".\n\n");
            text.append("Order Details:\n");
            if (order.getItems() != null) {
                order.getItems().forEach(item -> {
                    text.append("- ").append(item.getName())
                        .append(" (Qty: ").append(item.getQuantity())
                        .append(") - Rs. ").append(item.getPrice()).append("\n");
                });
            }
            text.append("\nTotal Amount: Rs. ").append(order.getTotalAmount()).append("\n");
            text.append("Delivery Address: ").append(order.getAddress() != null ? order.getAddress() : "N/A").append("\n");

            // Include AWB tracking info if available
            if (order.getAwbNumber() != null && !order.getAwbNumber().isBlank()) {
                text.append("\n--- Shipment Tracking ---\n");
                text.append("AWB Number: ").append(order.getAwbNumber()).append("\n");
                text.append("Courier: ").append(order.getCourierName() != null ? order.getCourierName() : "N/A").append("\n");
                if (order.getTrackingUrl() != null && !order.getTrackingUrl().isBlank()) {
                    text.append("Track your shipment: ").append(order.getTrackingUrl()).append("\n");
                }
            }

            text.append("\nThank you for shopping with us!\n\nBest regards,\nThe Shrinath Cycle Store Team");
            
            sendViaBrevoApi(toEmail, subject, text.toString(), null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send shipping update email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendCancellationEmail(String toEmail, Order order) {
        try {
            String productNames = order.getItems() != null && !order.getItems().isEmpty() 
                ? order.getItems().stream().map(item -> item.getName()).collect(java.util.stream.Collectors.joining(", ")) 
                : "items";
                
            String subject = "Cancellation Update - Shrinath Cycle Store";
            String text = "Hello,\n\nYour cancellation request for " + productNames
                    + " has been received. Refund status: " + safe(order.getRefundStatus())
                    + ".\n\nBest regards,\nThe Shrinath Cycle Store Team";
            sendViaBrevoApi(toEmail, subject, text, null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send cancellation email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendRefundEmail(String toEmail, Order order) {
        try {
            String productNames = order.getItems() != null && !order.getItems().isEmpty() 
                ? order.getItems().stream().map(item -> item.getName()).collect(java.util.stream.Collectors.joining(", ")) 
                : "items";
                
            String subject = "Refund Processed - Shrinath Cycle Store";
            String text = "Hello,\n\nYour refund for " + productNames
                    + " has been processed. Refund ID: " + safe(order.getRefundId())
                    + "\nRefund Amount: Rs. " + order.getRefundAmount()
                    + "\n\nBest regards,\nThe Shrinath Cycle Store Team";
            sendViaBrevoApi(toEmail, subject, text, null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send refund email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendReturnExchangeEmail(String toEmail, Order order, String requestType, String status) {
        try {
            String productNames = order.getItems() != null && !order.getItems().isEmpty() 
                ? order.getItems().stream().map(item -> item.getName()).collect(java.util.stream.Collectors.joining(", ")) 
                : "items";
                
            String subject = "Return/Exchange Update - Shrinath Cycle Store";
            String text = "Hello,\n\nYour " + requestType + " request for " + productNames
                    + " is now: " + status + ".\n\nBest regards,\nThe Shrinath Cycle Store Team";
            sendViaBrevoApi(toEmail, subject, text, null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send return/exchange email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendNewOrderAdminNotification(String adminEmail, Order order) {
        try {
            String subject = "🛒 New Order #" + order.getId() + " Received";

            String html = buildOrderEmailHtml(
                "New Order Received",
                "A new order has been placed on the store. Please review it in the admin panel.",
                order,
                "Order Information",
                "<tr><td style='padding:6px 12px;color:#374151;font-size:13px;'>Order ID</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>#" + order.getId() + "</td></tr>"
                    + "<tr style='background:#f9fafb;'><td style='padding:6px 12px;color:#374151;font-size:13px;'>User ID</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + order.getUserId() + "</td></tr>"
                    + "<tr><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment Method</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getPaymentMethod()) + "</td></tr>"
                    + "<tr style='background:#f9fafb;'><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment Status</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getPaymentStatus()) + "</td></tr>"
                    + "<tr><td style='padding:6px 12px;color:#374151;font-size:13px;'>Delivery Address</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getAddress()) + "</td></tr>",
                "Please log in to the admin panel to process this order."
            );

            sendViaBrevoApi(adminEmail, subject, null, html, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send new order admin notification to " + adminEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendLowStockAdminAlert(String adminEmail, Product product) {
        try {
            String subject = "⚠️ Low Stock Alert — " + product.getName();
            String text =
                    "Hello Admin,\n\n" +
                    "Stock is running low for the following product:\n\n" +
                    "Product: " + product.getName() + "\n" +
                    "Brand: " + (product.getBrand() != null ? product.getBrand() : "N/A") + "\n" +
                    "Category: " + (product.getCategory() != null ? product.getCategory() : "N/A") + "\n" +
                    "Remaining stock: " + product.getQuantity() + " units\n\n" +
                    "Please restock soon to avoid disruption.\n\n" +
                    "Best regards,\nShrinath Cycle Store System";
            sendViaBrevoApi(adminEmail, subject, text, null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send low-stock alert for product " + product.getId() + ": " + e.getMessage());
        }
    }

    @Async
    public void sendRestockNotification(String toEmail, Product product) {
        try {
            String subject = "✅ Back in Stock — " + product.getName();
            String text =
                    "Good news! The product you wanted is back in stock.\n\n" +
                    "Product: " + product.getName() + "\n" +
                    (product.getBrand() != null ? "Brand: " + product.getBrand() + "\n" : "") +
                    "Price: ₹" + (product.getPrice() != null ? product.getPrice().toPlainString() : "N/A") + "\n" +
                    "Available units: " + product.getQuantity() + "\n\n" +
                    "Hurry — limited stock! Visit us at shrinathcyclestore.com\n\n" +
                    "Best regards,\nThe Shrinath Cycle Store Team";
            sendViaBrevoApi(toEmail, subject, text, null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send restock notification to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendAbandonedCartEmail(String toEmail, String name, List<CartItem> items) {
        try {
            String subject = "🛒 You left items in your cart! - Shrinath Cycle Store";
            
            StringBuilder text = new StringBuilder();
            text.append("Hi ").append(name).append(",\n\n");
            text.append("We noticed you left some items in your cart. They are waiting for you!\n\n");
            text.append("Here is what you left behind:\n");
            
            for (CartItem item : items) {
                text.append("- ").append(item.getProduct().getName())
                    .append(" (Qty: ").append(item.getQuantity())
                    .append(") - ₹").append(item.getProduct().getPrice()).append("\n");
            }
            
            text.append("\nReturn to your cart to complete your order before they sell out!\n");
            text.append("Visit us at: http://localhost:3000/cart\n\n");
            text.append("Best regards,\nThe Shrinath Cycle Store Team");
            
            sendViaBrevoApi(toEmail, subject, text.toString(), null, null, null);
        } catch (Exception e) {
            System.err.println("Failed to send abandoned cart email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendPaymentUpdateEmail(String toEmail, Order order) {
        try {
            String subject = "Payment Confirmed 💳 — Order #" + order.getId() + " | Shrinath Cycle Store";

            String html = buildOrderEmailHtml(
                "Payment Confirmed!",
                "We have received your payment. Your updated GST Tax Invoice is attached.",
                order,
                "Payment Details",
                "<tr><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment Status</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getPaymentStatus()) + "</td></tr>"
                    + "<tr style='background:#f9fafb;'><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment Method</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + safe(order.getPaymentMethod()) + "</td></tr>"
                    + (order.getPaymentId() != null ? "<tr><td style='padding:6px 12px;color:#374151;font-size:13px;'>Payment ID</td>"
                    + "<td style='padding:6px 12px;color:#374151;font-size:13px;'>" + order.getPaymentId() + "</td></tr>" : ""),
                "Your updated GST Tax Invoice is attached as a PDF. Thank you for your payment!"
            );

            List<Map<String, Object>> attachments = null;
            try {
                byte[] pdfBytes = invoiceService.generateInvoice(order);
                if (pdfBytes != null && pdfBytes.length > 0) {
                    String base64Content = java.util.Base64.getEncoder().encodeToString(pdfBytes);
                    Map<String, Object> attachment = new HashMap<>();
                    attachment.put("name", "invoice-" + order.getId() + ".pdf");
                    attachment.put("content", base64Content);
                    attachments = List.of(attachment);
                }
            } catch (Exception ex) {
                System.err.println("Could not generate invoice attachment for order " + order.getId() + ": " + ex.getMessage());
            }

            sendViaBrevoApi(toEmail, subject, null, html, null, attachments);
        } catch (Exception e) {
            System.err.println("Failed to send payment confirmation email to " + toEmail + ": " + e.getMessage());
        }
    }

    @Async
    public void sendFeedbackAdminNotification(String adminEmail, String replyToEmail, String subject, String body) {
        try {
            sendViaBrevoApi(adminEmail, subject, body, null, replyToEmail, null);
        } catch (Exception e) {
            System.err.println("Failed to send feedback admin notification: " + e.getMessage());
        }
    }

    @Async
    public void sendFeedbackUserConfirmation(String toEmail, String adminEmail, String subject, String body) {
        try {
            sendViaBrevoApi(toEmail, subject, body, null, adminEmail, null);
        } catch (Exception e) {
            System.err.println("Failed to send feedback user confirmation: " + e.getMessage());
        }
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "N/A" : value;
    }

    /**
     * Builds a branded HTML email with a styled order items table.
     *
     * @param heading        Main heading text (e.g. "Thank you for your order!")
     * @param intro          Intro paragraph text
     * @param order          The Order entity (items + totals)
     * @param extraLabel     Label for the extra info section (e.g. "Order Details")
     * @param extraRows      Pre-built HTML &lt;tr&gt; rows for extra metadata
     * @param footerNote     Note shown below the items table
     */
    private String buildOrderEmailHtml(String heading, String intro, Order order,
                                       String extraLabel, String extraRows, String footerNote) {
        List<OrderItem> items = order.getItems() != null ? order.getItems() : List.of();

        // Build items rows
        StringBuilder itemRows = new StringBuilder();
        boolean alt = false;
        for (OrderItem item : items) {
            double lineTotal = item.getPrice() * item.getQuantity();
            String rowBg = alt ? "background:#f9fafb;" : "";
            alt = !alt;
            itemRows.append("<tr style='").append(rowBg).append("'>")
                .append("<td style='padding:10px 12px;color:#111827;font-size:13px;border-bottom:1px solid #e5e7eb;'>")
                    .append(escHtml(item.getName())).append("</td>")
                .append("<td style='padding:10px 12px;color:#374151;font-size:13px;border-bottom:1px solid #e5e7eb;text-align:center;'>")
                    .append(item.getQuantity()).append("</td>")
                .append("<td style='padding:10px 12px;color:#374151;font-size:13px;border-bottom:1px solid #e5e7eb;text-align:right;'>")
                    .append("&#8377;").append(String.format("%.2f", item.getPrice())).append("</td>")
                .append("<td style='padding:10px 12px;font-weight:600;color:#111827;font-size:13px;border-bottom:1px solid #e5e7eb;text-align:right;'>")
                    .append("&#8377;").append(String.format("%.2f", lineTotal)).append("</td>")
                .append("</tr>");
        }

        return "<!DOCTYPE html><html lang='en'><head><meta charset='UTF-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1.0'>"
            + "<title>" + escHtml(heading) + "</title></head>"
            + "<body style='margin:0;padding:0;background:#f3f4f6;font-family:Arial,Helvetica,sans-serif;'>"
            + "<table width='100%' cellpadding='0' cellspacing='0' style='background:#f3f4f6;padding:32px 0;'>"
            + "<tr><td align='center'>"
            + "<table width='600' cellpadding='0' cellspacing='0' style='background:#ffffff;border-radius:12px;"
                + "box-shadow:0 2px 8px rgba(0,0,0,0.08);overflow:hidden;max-width:600px;width:100%;'>"

            // ── Header bar
            + "<tr><td style='background:#1e40af;padding:28px 32px;text-align:center;'>"
            + "<h1 style='margin:0;color:#ffffff;font-size:22px;font-weight:700;letter-spacing:-0.3px;'>Shrinath Cycle Store</h1>"
            + "</td></tr>"

            // ── Heading + intro
            + "<tr><td style='padding:28px 32px 16px;'>"
            + "<h2 style='margin:0 0 10px;color:#111827;font-size:20px;font-weight:700;'>" + escHtml(heading) + "</h2>"
            + "<p style='margin:0;color:#4b5563;font-size:14px;line-height:1.6;'>" + escHtml(intro) + "</p>"
            + "</td></tr>"

            // ── Order items table
            + "<tr><td style='padding:0 32px 8px;'>"
            + "<p style='margin:0 0 10px;color:#1e40af;font-size:13px;font-weight:700;text-transform:uppercase;letter-spacing:0.5px;'>Order Summary</p>"
            + "<table width='100%' cellpadding='0' cellspacing='0' style='border-radius:8px;overflow:hidden;"
                + "border:1px solid #e5e7eb;font-size:13px;'>"
            + "<thead><tr style='background:#1e40af;'>"
            + "<th style='padding:10px 12px;color:#fff;font-size:12px;font-weight:600;text-align:left;'>Product Name</th>"
            + "<th style='padding:10px 12px;color:#fff;font-size:12px;font-weight:600;text-align:center;'>Qty</th>"
            + "<th style='padding:10px 12px;color:#fff;font-size:12px;font-weight:600;text-align:right;'>Unit Price</th>"
            + "<th style='padding:10px 12px;color:#fff;font-size:12px;font-weight:600;text-align:right;'>Total</th>"
            + "</tr></thead>"
            + "<tbody>" + itemRows + "</tbody>"
            + "<tfoot><tr style='background:#eff6ff;'>"
            + "<td colspan='3' style='padding:10px 12px;font-weight:700;color:#1e40af;font-size:13px;text-align:right;'>Grand Total</td>"
            + "<td style='padding:10px 12px;font-weight:700;color:#1e40af;font-size:14px;text-align:right;'>&#8377;"
                + String.format("%.2f", order.getTotalAmount()) + "</td>"
            + "</tr></tfoot>"
            + "</table></td></tr>"

            // ── Extra metadata rows
            + "<tr><td style='padding:16px 32px 8px;'>"
            + "<p style='margin:0 0 10px;color:#1e40af;font-size:13px;font-weight:700;text-transform:uppercase;letter-spacing:0.5px;'>" + escHtml(extraLabel) + "</p>"
            + "<table width='100%' cellpadding='0' cellspacing='0' style='border-radius:8px;overflow:hidden;"
                + "border:1px solid #e5e7eb;'>"
            + extraRows
            + "</table></td></tr>"

            // ── Footer note
            + "<tr><td style='padding:16px 32px 32px;'>"
            + "<p style='margin:0;color:#6b7280;font-size:12px;line-height:1.6;'>" + escHtml(footerNote) + "</p>"
            + "</td></tr>"

            // ── Bottom bar
            + "<tr><td style='background:#f9fafb;padding:16px 32px;border-top:1px solid #e5e7eb;text-align:center;'>"
            + "<p style='margin:0;color:#9ca3af;font-size:11px;'>Thank you for shopping with us!</p>"
            + "<p style='margin:4px 0 0;color:#9ca3af;font-size:11px;'>Shrinath Cycle Store &mdash; shrinathcyclestore.com</p>"
            + "</td></tr>"

            + "</table></td></tr></table></body></html>";
    }

    /** Escapes special HTML characters to prevent injection in email bodies. */
    private String escHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
