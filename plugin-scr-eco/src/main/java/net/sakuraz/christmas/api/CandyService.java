package net.sakuraz.christmas.api;

import java.io.IOException;
import java.util.UUID;

public interface CandyService {
   long getCandyBalance(UUID var1);

   void setCandyBalance(UUID var1, long var2) throws IOException;

   long addCandy(UUID var1, long var2) throws IOException;

   boolean spendCandy(UUID var1, long var2) throws IOException;
}
