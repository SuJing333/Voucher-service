package com.prizm.campaign;

import com.prizm.campaign.dto.CampaignStats;
import com.prizm.campaign.dto.FailureReason;
import com.prizm.campaign.model.Voucher;
import com.prizm.campaign.repository.VoucherRepository;
import com.prizm.campaign.service.CampaignStatsService;
import com.prizm.campaign.service.VoucherService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class CampaignStatsTest {

    @Autowired private CampaignStatsService statsService;
    @Autowired private VoucherService voucherService;
    @Autowired private VoucherRepository voucherRepository;

    @Test
    void seedStatsExcludeVoidedVouchers() {
        // Seed campaign 1: RAYA-0004 REDEEMED, RAYA-0005 VOID (was redeemed), 4 ACTIVE.
        CampaignStats stats = statsService.getStats(1L);
        assertEquals(1, stats.getRedeemedCount());
        assertEquals(4, stats.getActiveVoucherCount());
    }

    @Test
    void statsReflectRedeemAndVoid() {
        voucherService.redeem("RAYA-0002", "stats-user");
        assertEquals(2, statsService.getStats(1L).getRedeemedCount());

        voucherService.voidVoucher("RAYA-0002");
        CampaignStats stats = statsService.getStats(1L);
        assertEquals(1, stats.getRedeemedCount());
        assertEquals(3, stats.getActiveVoucherCount());
    }

    @Test
    void unknownCampaignIs404() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> statsService.getStats(999L));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void statsByClientCoversAllClientCampaigns() {
        assertEquals(2, statsService.getStatsForClient("ACME").size());
        assertTrue(statsService.getStatsForClient("NOBODY").isEmpty());
    }

    @Test
    void voucherWithMissingCampaignFailsCleanly() {
        Voucher orphan = new Voucher();
        orphan.setId(1000L);
        orphan.setCampaignId(999L);
        orphan.setCode("ORPH-0001");
        orphan.setStatus("ACTIVE");
        voucherRepository.save(orphan);

        assertEquals(FailureReason.CAMPAIGN_NOT_FOUND, voucherService.redeem("ORPH-0001", "u").getReason());
        assertEquals(FailureReason.CAMPAIGN_NOT_FOUND, voucherService.voidVoucher("ORPH-0001").getReason());
    }
}
