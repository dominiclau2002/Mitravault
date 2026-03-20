package com.scrooge.transaction.fraud;

/**
 * The three anomaly signals the fraud detection engine checks.
 */
public enum FraudSignal {

    /** Transaction amount is more than 3 standard deviations from client's baseline mean. */
    Z_SCORE,

    /** More than 5 transactions for this client in the last hour. */
    VELOCITY,

    /** Transaction country is more than 1000 km from client's most recent transaction country. */
    GEO_SHIFT
}
