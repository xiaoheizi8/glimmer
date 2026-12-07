package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.mapper.ModelCallLogMapper;
import cn.yzfy.glimmerserver.service.BillingService;
import cn.yzfy.glimmerserver.vo.BillingSummaryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class BillingServiceImpl implements BillingService {

    private final ModelCallLogMapper modelCallLogMapper;

    @Override
    public BillingSummaryVO summary(Long userId, LocalDate from, LocalDate to) {
        LocalDate f = from == null ? to == null ? LocalDate.now().minusDays(29) : to.minusDays(29) : from;
        LocalDate t = to == null ? LocalDate.now() : to;
        if (t.isBefore(f)) {
            LocalDate tmp = f;
            f = t;
            t = tmp;
        }
        if (java.time.temporal.ChronoUnit.DAYS.between(f, t) > 92) {
            f = t.minusDays(92);   // 最多回溯一个季度
        }
        List<Map<String, Object>> rows = modelCallLogMapper.dailyCost(userId, f, t);

        BillingSummaryVO vo = new BillingSummaryVO();
        vo.setFrom(f);
        vo.setTo(t);
        long calls = 0, pt = 0, ct = 0;
        BigDecimal cost = BigDecimal.ZERO;
        List<BillingSummaryVO.DailyCost> days = new java.util.ArrayList<>();
        for (Map<String, Object> r : rows) {
            BillingSummaryVO.DailyCost d = new BillingSummaryVO.DailyCost();
            Object day = r.get("day");
            if (day instanceof java.sql.Date sd) {
                d.setDay(sd.toLocalDate());
            } else if (day instanceof java.time.OffsetDateTime odt) {
                d.setDay(odt.toLocalDate());
            } else if (day instanceof java.time.LocalDate ld) {
                d.setDay(ld);
            } else {
                d.setDay(java.time.LocalDate.parse(String.valueOf(day).substring(0, 10)));
            }
            d.setProvider((String) r.get("provider"));
            d.setKind((String) r.get("kind"));
            d.setCalls(((Number) r.get("calls")).longValue());
            d.setPromptTokens(((Number) r.get("prompt_tokens")).longValue());
            d.setCompletionTokens(((Number) r.get("completion_tokens")).longValue());
            d.setCost((BigDecimal) r.get("cost_est"));
            days.add(d);
            calls += d.getCalls();
            pt += d.getPromptTokens();
            ct += d.getCompletionTokens();
            if (d.getCost() != null) {
                cost = cost.add(d.getCost());
            }
        }
        vo.setDays(days);
        vo.setTotalCalls(calls);
        vo.setTotalPromptTokens(pt);
        vo.setTotalCompletionTokens(ct);
        vo.setTotalCost(cost);
        return vo;
    }
}
