package cn.yzfy.glimmerserver.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 账单页数据（PRD「我的-账单」）。 */
@Data
public class BillingSummaryVO {

    private LocalDate from;
    private LocalDate to;

    /** 按天汇总 */
    private List<DailyCost> days;

    /** 区间合计 */
    private long totalCalls;
    private long totalPromptTokens;
    private long totalCompletionTokens;
    private BigDecimal totalCost;

    @Data
    public static class DailyCost {
        private LocalDate day;
        private String provider;
        private String kind;
        private long calls;
        private long promptTokens;
        private long completionTokens;
        private BigDecimal cost;
    }
}
