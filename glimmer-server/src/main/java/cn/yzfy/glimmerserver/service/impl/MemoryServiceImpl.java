package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.common.util.PgText;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.entity.MemoryItem;
import cn.yzfy.glimmerserver.mapper.MemoryItemMapper;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.MemoryService;
import cn.yzfy.glimmerserver.vo.MemoryVO;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 记忆管理：浏览/搜索/置顶/删除。summary 与 keywords 经 CryptoService 解密，
 * 解不出（历史密钥）标记 degraded 而非报错——用户至少能删。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemoryServiceImpl implements MemoryService {

    private final MemoryItemMapper memoryItemMapper;
    private final ObjectProvider<EmbeddingModel> embeddingModel;
    private final CryptoService cryptoService;
    private final GlimmerProperties props;

    @Override
    public List<MemoryVO> list(Long userId, int limit) {
        List<MemoryItem> rows = memoryItemMapper.selectList(Wrappers.<MemoryItem>lambdaQuery()
                .eq(MemoryItem::getUserId, userId)
                .orderByDesc(MemoryItem::getPinned)
                .orderByDesc(MemoryItem::getCreatedAt)
                .last("limit " + Math.min(Math.max(limit, 1), 100)));
        return rows.stream().map(this::toVo).toList();
    }

    @Override
    public List<MemoryVO> search(Long userId, String query, int topK) {
        if (query == null || query.isBlank()) {
            return list(userId, topK);
        }
        EmbeddingModel model = embeddingModel.getIfAvailable();
        if (model == null) {
            throw BizException.of(ErrorCode.LLM_UNAVAILABLE);
        }
        float[] vec = model.embed(query);
        List<MemoryItem> rows = memoryItemMapper.searchForManage(
                userId, PgText.vector(vec), Math.min(Math.max(topK, 1), 50));
        List<MemoryVO> out = new ArrayList<>();
        for (MemoryItem r : rows) {
            MemoryVO vo = toVo(r);
            vo.setScore(r.getScore());
            out.add(vo);
        }
        return out;
    }

    @Override
    public void setPinned(Long userId, Long memoryId, boolean pinned) {
        requireOwned(userId, memoryId);
        MemoryItem upd = new MemoryItem();
        upd.setId(memoryId);
        upd.setPinned(pinned);
        memoryItemMapper.updateById(upd);
    }

    @Override
    public void delete(Long userId, Long memoryId) {
        requireOwned(userId, memoryId);
        memoryItemMapper.deleteById(memoryId);
        log.info("memory deleted uid={} mid={}", userId, memoryId);
    }

    private void requireOwned(Long userId, Long memoryId) {
        MemoryItem m = memoryItemMapper.selectById(memoryId);
        if (m == null) {
            throw BizException.of(ErrorCode.NOT_FOUND);
        }
        if (!m.getUserId().equals(userId)) {
            throw BizException.of(ErrorCode.FORBIDDEN);
        }
    }

    private MemoryVO toVo(MemoryItem m) {
        MemoryVO vo = new MemoryVO();
        vo.setId(m.getId());
        vo.setModality(m.getModality());
        vo.setHeat(m.getHeat());
        vo.setPinned(m.getPinned());
        vo.setOccurredAt(m.getOccurredAt());
        vo.setCreatedAt(m.getCreatedAt());
        String plain = cryptoService.decrypt(m.getSummaryEnc());
        vo.setSummary(plain == null ? "（这条记忆暂时读不出来了，可以删除）" : plain);
        vo.setDegraded(plain == null);
        if (m.getKeywordsEnc() != null) {
            String kw = cryptoService.decrypt(m.getKeywordsEnc());
            if (kw != null) {
                vo.setKeywords(PgText.parseTextArray(kw));
            }
        }
        if (m.getTags() != null) {
            vo.setTags(PgText.parseTextArray(m.getTags()));
        }
        return vo;
    }
}
