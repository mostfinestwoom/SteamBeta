package com.example.steambeta.client;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class EmployeeLevelTest {
    @Test void levelChangesExactlyAtEachThreshold() {
        long[] energy = {0, 2, 3, 9, 10, 24, 25, 49, 50, 1000};
        int[] level = {1, 1, 2, 2, 3, 3, 4, 4, 5, 5};
        for (int i = 0; i < energy.length; i++)
            assertEquals(level[i], new ApiClient.Employee(1, "id", "alias", null, energy[i]).level(), "Energía " + energy[i]);
    }
}
