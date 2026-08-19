# Tokenization implementation notes

This document records the tokenization and subscription changes added to this workshop. It complements [README_TOKENIZATION.md](README_TOKENIZATION.md), which describes the exercise.

## Implemented flow

1. The Drop-in submits a zero-auth payment to `POST /api/subscription-create`.
2. The payment request sets `storePaymentMethod: true`, the shopper reference, and the `SUBSCRIPTION` recurring processing model.
3. Adyen sends a successful `AUTHORISATION` webhook containing `recurring.recurringDetailReference`.
4. The application validates the webhook HMAC, then stores that value as the shopper's stored-payment-method ID.
5. `POST /api/subscription-payment` charges the stored payment method for EUR 5.00.
6. `POST /api/subscriptions-cancel` deletes the stored payment method in Adyen and removes the local copy.

## Files changed for tokenization

| File | Change |
| --- | --- |
| `src/main/java/com/adyen/workshop/services/StoredPaymentTokenStore.java` | New in-memory, shopper-to-token store for the workshop. |
| `src/main/java/com/adyen/workshop/controllers/ApiController.java` | Added recurring subscription charge and cancellation endpoints. |
| `src/main/java/com/adyen/workshop/controllers/WebhookController.java` | Validates every webhook item before saving a token received in a successful authorisation event. |

The existing `adyenWebImplementation.js` already submits to `/api/subscription-create` with a zero amount, so no JavaScript change was required for this implementation.

## API endpoints

### Create a stored payment method

`POST /api/subscription-create`

This is called by Adyen Drop-in. It creates a EUR 0 authorization and requests that Adyen store the payment method. A token becomes available only after the webhook is received and validated.

### Charge a subscription

`POST /api/subscription-payment?shopperReference=SHOPPER_UNIQUE_ID_123`

Charges EUR 5.00 using the token stored for the shopper. If `shopperReference` is omitted, the workshop default is used.

### Cancel a subscription

`POST /api/subscriptions-cancel?shopperReference=SHOPPER_UNIQUE_ID_123`

Deletes the stored payment method at Adyen, then removes it from the application's local token store. If `shopperReference` is omitted, the workshop default is used.

## Webhook configuration

Configure an Adyen Standard webhook to call:

`https://<your-public-host>/webhooks`

Set `ADYEN_HMAC_KEY` in the runtime environment. The application only stores a token after HMAC validation succeeds. For local development, expose port 8080 through a secure public tunnel or a hosted development environment.

## Testing sequence

1. Start the app with `./gradlew bootRun` (Windows: `./gradlew.bat bootRun`).
2. Open `http://localhost:8080/checkout?type=dropin`.
3. Complete the zero-auth card flow using an Adyen test card.
4. Confirm that an `AUTHORISATION` webhook reaches `/webhooks` and that the application logs receipt of the stored payment method.
5. Call `POST /api/subscription-payment` to make the EUR 5.00 recurring charge.
6. Call `POST /api/subscriptions-cancel` to delete the token.
7. Confirm another `POST /api/subscription-payment` is rejected because no local token remains.

## Important limitations before production

- `StoredPaymentTokenStore` is in-memory. Its contents are lost when the application restarts.
- Store payment-method IDs in durable, encrypted storage, scoped to an authenticated shopper; do not use the hard-coded workshop shopper reference in production.
- Do not log payment method data, API keys, client keys, or HMAC keys.
- Ensure each recurring charge uses an appropriate merchant reference and idempotency strategy.
- Do not put Adyen secrets in a committed `application.properties` file. Use environment variables or a secret manager, and rotate any secrets that have been committed.
