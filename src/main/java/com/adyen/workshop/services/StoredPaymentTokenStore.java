package com.adyen.workshop.services;

import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Workshop-only storage for a shopper's Adyen stored-payment-method ID.
 *
 * Replace this with durable, encrypted storage before deploying. A token is
 * associated with a shopper reference and must never be treated as global.
 */
@Service
public class StoredPaymentTokenStore {
    private final ConcurrentMap<String, String> tokensByShopper = new ConcurrentHashMap<>();

    public void save(String shopperReference, String storedPaymentMethodId) {
        tokensByShopper.put(shopperReference, storedPaymentMethodId);
    }

    public Optional<String> find(String shopperReference) {
        return Optional.ofNullable(tokensByShopper.get(shopperReference));
    }

    public void remove(String shopperReference) {
        tokensByShopper.remove(shopperReference);
    }
}
