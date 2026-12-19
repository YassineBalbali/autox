package com.autox.push;

/**
 * A send that may work if tried again. Its message is written to be safe to store: a status and
 * an error code, never a token or a payload.
 */
public class PushDeliveryException extends RuntimeException {

    public PushDeliveryException(String message) {
        super(message);
    }
}
