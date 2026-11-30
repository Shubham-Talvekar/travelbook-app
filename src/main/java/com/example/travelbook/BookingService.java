package com.example.travelbook;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@Service
public class BookingService {
 private final JdbcTemplate db;
 public BookingService(JdbcTemplate db){this.db=db;}
 public List<Map<String,Object>> trips(String from,String to){return db.queryForList("SELECT * FROM trips WHERE origin LIKE ? AND destination LIKE ? ORDER BY departure", "%"+from+"%", "%"+to+"%");}
 static boolean validSeats(int n){return n>=1 && n<=6;}
 @Transactional public Map<String,Object> book(long tripId,int seats,String passenger){
 if(!validSeats(seats)||passenger==null||passenger.isBlank()||passenger.length()>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid booking");
 int changed=db.update("UPDATE trips SET available=available-? WHERE id=? AND available>=?",seats,tripId,seats);
 if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Seats unavailable");
 String ref=UUID.randomUUID().toString();
 db.update("INSERT INTO bookings(ref,trip_id,passenger,seats,total) SELECT ?,id,?,?,fare*? FROM trips WHERE id=?",ref,passenger,seats,seats,tripId);
 return db.queryForMap("SELECT ref,seats,total FROM bookings WHERE ref=?",ref);
 }
}
