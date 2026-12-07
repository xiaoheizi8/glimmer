package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.vo.BillingSummaryVO;

import java.time.LocalDate;

/**
 * 账单：v_cost_daily 按用户聚合（PRD 原型「我的-账单」数据源）。
 */
public interface BillingService {

    BillingSummaryVO summary(Long userId, LocalDate from, LocalDate to);
}
