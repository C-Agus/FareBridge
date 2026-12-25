package com.farebridge.planning;

import java.util.List;

/**
 * What a search found. The components are the fields of the JSON response.
 *
 * @param itineraries empty if no trip matches, which is not an error (PLN-06)
 */
record SearchResult(SearchWindow window, List<Itinerary> itineraries) {}
