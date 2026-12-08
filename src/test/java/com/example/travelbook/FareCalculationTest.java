package com.example.travelbook;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FareCalculationTest {

    @Test
    void testTotalFare() {

        int fare = 500;
        int seats = 2;

        int total = fare * seats;

        assertEquals(1000, total);
    }
}
