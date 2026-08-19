package com.adyen.workshop.controllers;

import com.adyen.model.RequestOptions;
import com.adyen.model.checkout.*;
import com.adyen.workshop.configurations.ApplicationConfiguration;
import com.adyen.workshop.services.StoredPaymentTokenStore;
import com.adyen.service.checkout.PaymentsApi;
import com.adyen.service.checkout.RecurringApi;
import com.adyen.service.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.view.RedirectView;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ApiController {
    private static final String DEFAULT_SHOPPER_REFERENCE = "SHOPPER_UNIQUE_ID_123";
    private static final long SUBSCRIPTION_AMOUNT_VALUE = 500L;

    private final Logger log = LoggerFactory.getLogger(ApiController.class);

    private final PaymentsApi paymentsApi;
    private final RecurringApi recurringApi;
    private final ApplicationConfiguration applicationConfiguration;
    private final StoredPaymentTokenStore storedPaymentTokenStore;

    // Constructor injection for PaymentsApi, RecurringApi, and ApplicationConfiguration
    public ApiController(PaymentsApi paymentsApi, RecurringApi recurringApi,
                         ApplicationConfiguration applicationConfiguration,
                         StoredPaymentTokenStore storedPaymentTokenStore) {
        this.paymentsApi = paymentsApi;
        this.recurringApi = recurringApi;
        this.applicationConfiguration = applicationConfiguration;
        this.storedPaymentTokenStore = storedPaymentTokenStore;
    }

    /* ========================================================================
     * EXISTING PAYMENT ENDPOINTS (ADVANCED FLOW & 3DS2)
     * ======================================================================== */

    @PostMapping("/paymentMethods")
    public ResponseEntity<PaymentMethodsResponse> paymentMethods() throws IOException, ApiException {
        var paymentMethodsRequest = new PaymentMethodsRequest();
        paymentMethodsRequest.setMerchantAccount(applicationConfiguration.getAdyenMerchantAccount());
        paymentMethodsRequest.setChannel(PaymentMethodsRequest.ChannelEnum.WEB);
        // This checkout currently creates a card token through a EUR 0 authorization.
        // Redirect methods such as iDEAL do not support AUTHORISE_ZERO.
        paymentMethodsRequest.setAllowedPaymentMethods(List.of("scheme"));

        log.info("Retrieving available payment methods: {}", paymentMethodsRequest);
        var response = paymentsApi.paymentMethods(paymentMethodsRequest);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> payments(@RequestBody PaymentRequest body) throws IOException, ApiException {
        var paymentRequest = new PaymentRequest();

        var amount = new Amount().currency("EUR").value(9998L); // €99.98 standard charge
        paymentRequest.setAmount(amount);
        paymentRequest.setMerchantAccount(applicationConfiguration.getAdyenMerchantAccount());
        paymentRequest.setChannel(PaymentRequest.ChannelEnum.WEB);
        paymentRequest.setPaymentMethod(body.getPaymentMethod());
        paymentRequest.setReference(UUID.randomUUID().toString());
        paymentRequest.setReturnUrl("http://localhost:8080/api/handleShopperRedirect");

        // 3DS2 Redirect parameters
        var authenticationData = new AuthenticationData();
        authenticationData.setAttemptAuthentication(AuthenticationData.AttemptAuthenticationEnum.ALWAYS);
        paymentRequest.setAuthenticationData(authenticationData);
        paymentRequest.setOrigin("http://localhost:8080");
        paymentRequest.setBrowserInfo(body.getBrowserInfo());
        paymentRequest.setShopperIP("192.168.0.1");
        paymentRequest.setShopperInteraction(PaymentRequest.ShopperInteractionEnum.ECOMMERCE);

        log.info("Standard payment request: {}", paymentRequest);
        var response = paymentsApi.payments(paymentRequest);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/payments/details")
    public ResponseEntity<PaymentDetailsResponse> paymentsDetails(@RequestBody PaymentDetailsRequest detailsRequest) throws IOException, ApiException {
        log.info("Payment details request: {}", detailsRequest);
        var response = paymentsApi.paymentsDetails(detailsRequest);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/handleShopperRedirect")
    public RedirectView redirect(@RequestParam(required = false) String payload, @RequestParam(required = false) String redirectResult) throws IOException, ApiException {
        var paymentDetailsRequest = new PaymentDetailsRequest();
        PaymentCompletionDetails paymentCompletionDetails = new PaymentCompletionDetails();

        if (redirectResult != null && !redirectResult.isEmpty()) {
            paymentCompletionDetails.redirectResult(redirectResult);
        } else if (payload != null && !payload.isEmpty()) {
            paymentCompletionDetails.payload(payload);
        }

        paymentDetailsRequest.setDetails(paymentCompletionDetails);
        var paymentsDetailsResponse = paymentsApi.paymentsDetails(paymentDetailsRequest);

        String redirectURL = "http://localhost:8080/result/";
        switch (paymentsDetailsResponse.getResultCode()) {
            case AUTHORISED -> redirectURL += "success";
            case PENDING, RECEIVED -> redirectURL += "pending";
            case REFUSED -> redirectURL += "failed";
            default -> redirectURL += "error";
        }
        return new RedirectView(redirectURL + "?reason=" + paymentsDetailsResponse.getResultCode());
    }

    /* ========================================================================
     * TOKENIZATION & SUBSCRIPTION ENDPOINTS
     * ======================================================================== */

    /**
     * Step 1: Perform Zero-Auth payment (€0.00) to create a token.
     */
    @PostMapping("/subscription-create")
    public ResponseEntity<PaymentResponse> createSubscription(@RequestBody PaymentRequest body) throws IOException, ApiException {
        var paymentRequest = new PaymentRequest();

        // Zero-Auth payment setup (Amount = 0)
        var amount = new Amount().currency("EUR").value(0L);
        paymentRequest.setAmount(amount);
        paymentRequest.setMerchantAccount(applicationConfiguration.getAdyenMerchantAccount());
        paymentRequest.setChannel(PaymentRequest.ChannelEnum.WEB);
        paymentRequest.setPaymentMethod(body.getPaymentMethod());
        paymentRequest.setReference("SUB-CREATE-" + UUID.randomUUID());
        paymentRequest.setReturnUrl("http://localhost:8080/api/handleShopperRedirect");

        // Tokenization configuration
        paymentRequest.setShopperReference(DEFAULT_SHOPPER_REFERENCE);
        paymentRequest.setStorePaymentMethod(true);
        paymentRequest.setRecurringProcessingModel(PaymentRequest.RecurringProcessingModelEnum.SUBSCRIPTION);
        paymentRequest.setShopperInteraction(PaymentRequest.ShopperInteractionEnum.ECOMMERCE);

        log.info("Creating a zero-auth stored payment method for shopper {}", DEFAULT_SHOPPER_REFERENCE);
        PaymentResponse response = paymentsApi.payments(paymentRequest);
        return ResponseEntity.ok(response);
    }

    /**
     * Charges the shopper's token created by subscription-create. The token is
     * received asynchronously in the AUTHORISATION webhook and stored by shopper reference.
     */
    @PostMapping("/subscription-payment")
    public ResponseEntity<PaymentResponse> chargeSubscription(
            @RequestParam(defaultValue = DEFAULT_SHOPPER_REFERENCE) String shopperReference) throws IOException, ApiException {
        var storedPaymentMethodId = storedPaymentTokenStore.find(shopperReference)
                .orElseThrow(() -> new IllegalArgumentException("No stored payment method exists for this shopper."));

        var cardDetails = new CardDetails();
        cardDetails.setType(CardDetails.TypeEnum.SCHEME);
        cardDetails.setStoredPaymentMethodId(storedPaymentMethodId);

        var paymentRequest = new PaymentRequest();
        paymentRequest.setAmount(new Amount().currency("EUR").value(SUBSCRIPTION_AMOUNT_VALUE));
        paymentRequest.setMerchantAccount(applicationConfiguration.getAdyenMerchantAccount());
        paymentRequest.setReference("SUB-CHARGE-" + UUID.randomUUID());
        paymentRequest.setPaymentMethod(new CheckoutPaymentMethod(cardDetails));
        paymentRequest.setShopperReference(shopperReference);
        paymentRequest.setShopperInteraction(PaymentRequest.ShopperInteractionEnum.CONTAUTH);
        paymentRequest.setRecurringProcessingModel(PaymentRequest.RecurringProcessingModelEnum.SUBSCRIPTION);

        log.info("Charging stored payment method for shopper {}", shopperReference);
        return ResponseEntity.ok(paymentsApi.payments(paymentRequest));
    }

    /** Deletes the shopper's stored payment method in Adyen and from the workshop store. */
    @PostMapping("/subscriptions-cancel")
    public ResponseEntity<Void> cancelSubscription(
            @RequestParam(defaultValue = DEFAULT_SHOPPER_REFERENCE) String shopperReference) throws IOException, ApiException {
        var storedPaymentMethodId = storedPaymentTokenStore.find(shopperReference)
                .orElseThrow(() -> new IllegalArgumentException("No stored payment method exists for this shopper."));

        recurringApi.deleteTokenForStoredPaymentDetails(
                shopperReference, storedPaymentMethodId, applicationConfiguration.getAdyenMerchantAccount());
        storedPaymentTokenStore.remove(shopperReference);
        log.info("Deleted stored payment method for shopper {}", shopperReference);
        return ResponseEntity.noContent().build();
    }
    /**
     * Step 4: Revoke/Cancel the stored payment method token via RecurringApi.
     */
}
