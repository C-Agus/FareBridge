package com.farebridge.booking;

import com.farebridge.commission.CommissionRate;
import com.farebridge.money.Money;
import com.farebridge.planning.Itinerary;
import com.farebridge.planning.Leg;
import com.farebridge.planning.OperatorSummary;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a rider sees before paying (BKG-01): what they buy, and who gets the money. The components are the fields of the
 * JSON response.
 *
 * @param commissionBasisPoints the platform's rate, in hundredths of a percent
 * @param operatorShares one per operator, in travel order. With the platform's fee they add up to the total.
 */
record Checkout(
        List<Leg> legs, Money total, int commissionBasisPoints, List<OperatorShare> operatorShares, Money platformFee) {

    static Checkout of(Itinerary itinerary, CommissionRate rate) {
        Money platformFee = Money.usd(0);
        Map<OperatorSummary, Money> shares = new LinkedHashMap<>();
        for (Leg leg : itinerary.legs()) {
            // Per leg, because a fee on the total could differ by a cent, and couldn't be told apart by operator (SET-04).
            Money fee = rate.feeOn(leg.fare());
            platformFee = platformFee.plus(fee);
            shares.merge(leg.operator(), leg.fare().minus(fee), Money::plus);
        }
        return new Checkout(
                itinerary.legs(),
                itinerary.total(),
                rate.basisPoints(),
                shares.entrySet().stream()
                        .map(share -> new OperatorShare(share.getKey(), share.getValue()))
                        .toList(),
                platformFee);
    }

    /**
     * Changes if anything that the rider sees changes. The client sends it back with the payment, so that nobody pays
     * for something else than what they agreed to. It isn't a secret and proves nothing else.
     */
    @JsonProperty("fingerprint")
    String fingerprint() {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // Every Java platform must have it.
        }
    }
}
