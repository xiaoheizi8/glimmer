package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.service.MemoryService;
import cn.yzfy.glimmerserver.vo.MemoryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 记忆管理（PRD「记忆可见可删」）。
 */
@RestController
@RequestMapping("/api/memories")
@RequiredArgsConstructor
public class MemoryController {

    private final MemoryService memoryService;

    @GetMapping
    public R<List<MemoryVO>> list(@RequestParam(defaultValue = "50") int limit) {
        return R.ok(memoryService.list(UserContext.get(), limit));
    }

    @GetMapping("/search")
    public R<List<MemoryVO>> search(@RequestParam String q,
                                    @RequestParam(defaultValue = "10") int topK) {
        return R.ok(memoryService.search(UserContext.get(), q, topK));
    }

    /** body: {"pinned": true|false} */
    @PostMapping("/{id}/pin")
    public R<Void> pin(@PathVariable Long id, @RequestBody Map<String, Boolean> body) {
        memoryService.setPinned(UserContext.get(), id,
                Boolean.TRUE.equals(body.get("pinned")));
        return R.ok();
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        memoryService.delete(UserContext.get(), id);
        return R.ok();
    }
}
