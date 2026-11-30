package com.example.travelbook;
import java.util.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api")
public class BookingController {
 private final BookingService service;
 public BookingController(BookingService service){this.service=service;}
 @GetMapping("/trips") public List<Map<String,Object>> trips(@RequestParam(defaultValue="") String from,@RequestParam(defaultValue="") String to){return service.trips(from,to);}
 public record Request(long tripId,int seats,String passenger){}
 @PostMapping("/bookings") public Map<String,Object> book(@RequestBody Request r){return service.book(r.tripId(),r.seats(),r.passenger());}
}
