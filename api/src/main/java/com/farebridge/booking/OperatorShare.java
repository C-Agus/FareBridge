package com.farebridge.booking;

import com.farebridge.money.Money;
import com.farebridge.planning.OperatorSummary;

/** What one operator gets of a rider's payment: the fares of its legs without the platform's fee. */
record OperatorShare(OperatorSummary operator, Money amount) {}
