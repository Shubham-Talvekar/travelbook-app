package com.example.travelbook;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BookingServiceTest { @Test void seatLimits(){assertFalse(BookingService.validSeats(0));assertTrue(BookingService.validSeats(1));assertTrue(BookingService.validSeats(6));assertFalse(BookingService.validSeats(7));} }
