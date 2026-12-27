package com.example.steambeta.client;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class AvatarTest {
    @Test void codesSurviveSavingAndUnknownValuesStayDrawable() {
        for (int trait = 0; trait < Avatar.TRAITS.length; trait++) {
            assertTrue(Avatar.TRAITS[trait].options().length <= 10);
            for (int option = 0; option < Avatar.TRAITS[trait].options().length; option++) {
                int[] choice = new int[6]; choice[trait] = option;
                assertArrayEquals(choice, Avatar.decode(Avatar.encode(choice), "account"));
                assertEquals(48, Avatar.draw(choice, 48).getPrefWidth());
            }
        }
        assertArrayEquals(new int[]{3, 0, 0, 0, 0, 0}, Avatar.decode("3-9-9-9-9-9", "account"));
        assertArrayEquals(Avatar.decode(null, "account"), Avatar.decode("invalid", "account"));
    }
}
