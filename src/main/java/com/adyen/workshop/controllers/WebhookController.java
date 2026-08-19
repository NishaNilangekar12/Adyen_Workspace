package com.adyen.workshop.controllers;

import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.util.HMACValidator;
import com.adyen.workshop.configurations.ApplicationConfiguration;
import com.adyen.workshop.services.StoredPaymentTokenStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import org.springframework.web.bind.annotation.RestController;


import java.security.SignatureException;

/**
 * REST controller for receiving Adyen webhook notifications
 */
@RestController
public class WebhookController {
    private static final String DEFAULT_SHOPPER_REFERENCE = "SHOPPER_UNIQUE_ID_123";
    private final Logger log = LoggerFactory.getLogger(WebhookController.class);

    private final ApplicationConfiguration applicationConfiguration;

    private final HMACValidator hmacValidator;
    private final StoredPaymentTokenStore storedPaymentTokenStore;


    @Autowired
    public WebhookController(ApplicationConfiguration applicationConfiguration, HMACValidator hmacValidator,
                             StoredPaymentTokenStore storedPaymentTokenStore) {
        this.applicationConfiguration = applicationConfiguration;
        this.hmacValidator = hmacValidator;
        this.storedPaymentTokenStore = storedPaymentTokenStore;
    }

    // Step 16 - Validate the HMAC signature using the ADYEN_HMAC_KEY
        @PostMapping("/webhooks")
    public ResponseEntity<String> webhooks(@RequestBody String json) throws Exception {
        log.info("Received: {}", json);
        var notificationRequest = NotificationRequest.fromJson(json);
        try {
            for (NotificationRequestItem item : notificationRequest.getNotificationItems()) {
                if (!hmacValidator.validateHMAC(item, applicationConfiguration.getAdyenHmacKey())) {
                    log.warn("Could not validate HMAC signature for incoming webhook message: {}", item);
                    return ResponseEntity.unprocessableEntity().build();
                }

                if ("AUTHORISATION".equals(item.getEventCode()) && item.isSuccess()) {
                    var storedPaymentMethodId = item.getAdditionalData().get("recurring.recurringDetailReference");
                    if (storedPaymentMethodId != null && !storedPaymentMethodId.isBlank()) {
                        storedPaymentTokenStore.save(DEFAULT_SHOPPER_REFERENCE, storedPaymentMethodId);
                        log.info("Stored payment method received for shopper {}", DEFAULT_SHOPPER_REFERENCE);
                    }
                }

                log.info("Received webhook with event {}", item.getEventCode());
            }

            return ResponseEntity.accepted().build();
        } catch (SignatureException e) {
            // Handle invalid signature
            return ResponseEntity.unprocessableEntity().build();
        } catch (Exception e) {
            // Handle all other errors
            return ResponseEntity.status(500).build();
        }

        

    }

    
}
