package com.prizm.campaign.service;

import com.prizm.campaign.dto.CampaignStats;
import com.prizm.campaign.model.Campaign;
import com.prizm.campaign.model.Voucher;
import com.prizm.campaign.repository.CampaignRepository;
import com.prizm.campaign.repository.VoucherRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

@Service
public class CampaignStatsService {

    private final CampaignRepository campaignRepository;
    private final VoucherRepository voucherRepository;

    public CampaignStatsService(CampaignRepository campaignRepository,
                                VoucherRepository voucherRepository) {
        this.campaignRepository = campaignRepository;
        this.voucherRepository = voucherRepository;
    }

    public CampaignStats getStats(Long campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Campaign " + campaignId + " not found"));
        return buildStats(campaign);
    }

    public List<CampaignStats> getStatsForClient(String clientCode) {
        List<CampaignStats> out = new ArrayList<>();
        for (Campaign c : campaignRepository.findByClientCode(clientCode)) {
            out.add(buildStats(c));
        }
        return out;
    }

    /**
     * One voucher query per campaign. redeemedCount counts vouchers whose status is REDEEMED,
     * so vouchers voided after redemption are no longer included.
     */
    private CampaignStats buildStats(Campaign campaign) {
        int redeemed = 0;
        int active = 0;

        for (Voucher v : voucherRepository.findByCampaignId(campaign.getId())) {
            if ("REDEEMED".equals(v.getStatus())) {
                redeemed++;
            } else if ("ACTIVE".equals(v.getStatus())) {
                active++;
            }
        }

        CampaignStats stats = new CampaignStats();
        stats.setCampaignId(campaign.getId());
        stats.setName(campaign.getName());
        stats.setTotalStock(campaign.getTotalStock());
        stats.setRemainingStock(campaign.getRemainingStock());
        stats.setRedeemedCount(redeemed);
        stats.setActiveVoucherCount(active);
        return stats;
    }
}
