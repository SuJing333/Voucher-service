package com.prizm.campaign;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RedeemValidationTest {

    @Autowired private MockMvc mvc;

    @Test
    void blankUserIdIsRejected() throws Exception {
        mvc.perform(post("/vouchers/RAYA-0002/redeem").param("userId", "   "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void emptyUserIdIsRejected() throws Exception {
        mvc.perform(post("/vouchers/RAYA-0002/redeem").param("userId", ""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingUserIdIsRejected() throws Exception {
        mvc.perform(post("/vouchers/RAYA-0002/redeem"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void userIdLongerThan80IsRejected() throws Exception {
        mvc.perform(post("/vouchers/RAYA-0002/redeem").param("userId", "u".repeat(81)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void userIdOf80CharsIsAccepted() throws Exception {
        mvc.perform(post("/vouchers/RAYA-0002/redeem").param("userId", "u".repeat(80)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("OK"));
    }
}
