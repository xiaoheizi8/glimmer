package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.dto.SettingUpdateDTO;
import cn.yzfy.glimmerserver.service.AuthService;
import cn.yzfy.glimmerserver.service.BillingService;
import cn.yzfy.glimmerserver.service.SettingService;
import cn.yzfy.glimmerserver.vo.BillingSummaryVO;
import cn.yzfy.glimmerserver.vo.SettingVO;
import cn.yzfy.glimmerserver.vo.UserVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class UserController {

    private final AuthService authService;
    private final SettingService settingService;
    private final BillingService billingService;

    @GetMapping("/user/me")
    public R<UserVO> me() {
        return R.ok(authService.me(UserContext.get()));
    }

    /** 「我的」页：设置（默认人格 + 关怀开关/静默/日限）。 */
    @GetMapping("/settings")
    public R<SettingVO> getSettings() {
        return R.ok(settingService.get(UserContext.get()));
    }

    @PutMapping("/settings")
    public R<SettingVO> updateSettings(@RequestBody @Valid SettingUpdateDTO dto) {
        return R.ok(settingService.update(UserContext.get(), dto));
    }

    /** 账单页数据（v_cost_daily，最多回溯 92 天）。 */
    @GetMapping("/billing/summary")
    public R<BillingSummaryVO> billing(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return R.ok(billingService.summary(UserContext.get(), from, to));
    }
}
