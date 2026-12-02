package com.prizm.campaign;

import com.prizm.campaign.dto.FailureReason;
import com.prizm.campaign.dto.RedeemResponse;
import com.prizm.campaign.model.Redemption;
import com.prizm.campaign.repository.CampaignRepository;
import com.prizm.campaign.repository.RedemptionRepository;
import com.prizm.campaign.repository.VoucherRepository;
import com.prizm.campaign.service.VoucherService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class VoidVoucherTest {

    @Autowired private VoucherService voucherService;
    @Autowired private CampaignRepository campaignRepository;
    @Autowired private VoucherRepository voucherRepository;
    @Autowired private RedemptionRepository redemptionRepository;

    private int stock(long campaignId) {
        return campaignRepository.findById(campaignId).get().getRemainingStock();
    }

    @Test
    void voidingRedeemedVoucherRestoresStockAndMarksRedemption() {
        voucherService.redeem("RAYA-0002", "void-user");
        int before = stock(1L);

        RedeemResponse res = voucherService.voidVoucher("RAYA-0002");

        assertEquals("OK", res.getResult());
        assertEquals(before + 1, stock(1L));
        assertEquals(before + 1, res.getRemainingStock());
        assertEquals("VOID", voucherRepository.findByCode("RAYA-0002").getStatus());
        List<Redemption> rows = redemptionRepository.findByVoucherId(
                voucherRepository.findByCode("RAYA-0002").getId());
        assertEquals(1, rows.size());
        assertNotNull(rows.get(0).getVoidedAt());
    }

    @Test
    void voidingNeverRaisesStockAboveTotal() {
        // Seed campaign 1 is already at remaining == total despite RAYA-0004 being redeemed.
        assertEquals(campaignRepository.findById(1L).get().getTotalStock(), stock(1L));

        assertEquals("OK", voucherService.voidVoucher("RAYA-0004").getResult());

        assertEquals(campaignRepository.findById(1L).get().getTotalStock(), stock(1L));
    }

    @Test
    void voidingActiveVoucherLeavesStockUnchanged() {
        int before = stock(1L);

        assertEquals("OK", voucherService.voidVoucher("RAYA-0002").getResult());

        assertEquals(before, stock(1L));
        assertEquals("VOID", voucherRepository.findByCode("RAYA-0002").getStatus());
    }

    @Test
    void voidingAlreadyVoidVoucherIsRejected() {
        int before = stock(1L);

        RedeemResponse res = voucherService.voidVoucher("RAYA-0005");

        assertEquals(FailureReason.VOUCHER_VOID, res.getReason());
        assertEquals(before, stock(1L));
    }

    @Test
    void voidingUnknownVoucherFails() {
        assertEquals(FailureReason.VOUCHER_NOT_FOUND, voucherService.voidVoucher("NOPE-9999").getReason());
    }

    @Test
    void voidingRedeemedVoucherFreesUserLimitSlot() {
        voucherService.redeem("RAYA-0002", "void-user");
        voucherService.redeem("RAYA-0003", "void-user");
        assertEquals(FailureReason.USER_LIMIT_REACHED, voucherService.redeem("RAYA-0006", "void-user").getReason());

        voucherService.voidVoucher("RAYA-0002");

        assertEquals("OK", voucherService.redeem("RAYA-0006", "void-user").getResult());
    }
}
