package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.dto.PersonaSaveDTO;
import cn.yzfy.glimmerserver.entity.Persona;
import cn.yzfy.glimmerserver.mapper.PersonaMapper;
import cn.yzfy.glimmerserver.service.ContentModerationService;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.vo.PersonaTemplateVO;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class PersonaServiceImpl implements PersonaService {

    private final PersonaMapper personaMapper;
    private final CryptoService cryptoService;
    private final ContentModerationService moderationService;
    private final Map<String, String> fileCache = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private volatile List<PersonaTemplateVO> templates = List.of();

    @PostConstruct
    void loadTemplates() {
        try (InputStream in = new ClassPathResource("persona/templates.json").getInputStream()) {
            templates = objectMapper.readValue(in, new TypeReference<>() {
            });
            log.info("人格模板库加载：{} 个", templates.size());
        } catch (Exception e) {
            log.warn("人格模板库加载失败（端侧模板区将为空）：{}", e.toString());
        }
    }

    @Override
    public String getSystemPrompt(String code) {
        Persona p = personaMapper.selectById(code);
        if (p != null && p.getPromptEnc() != null && p.getPromptEnc().length > 0) {
            String plain = cryptoService.decrypt(p.getPromptEnc());
            if (plain != null) {
                return plain;
            }
        }
        return fileCache.computeIfAbsent(code, this::loadBundled);
    }

    @Override
    public String getDisplayName(String code) {
        Persona p = personaMapper.selectById(code);
        return p != null ? p.getName() : "微光";
    }

    @Override
    public List<Persona> listOfficial() {
        return personaMapper.selectList(Wrappers.<Persona>lambdaQuery()
                .eq(Persona::getStatus, "official")
                .orderByAsc(Persona::getSort));
    }

    @Override
    public List<Persona> listForUser(Long userId) {
        List<Persona> all = new ArrayList<>(listOfficial());
        all.addAll(personaMapper.selectList(Wrappers.<Persona>lambdaQuery()
                .eq(Persona::getStatus, "ugc")
                .eq(Persona::getUserId, userId)
                .orderByDesc(Persona::getCreatedAt)));
        return all;
    }

    @Override
    public List<PersonaTemplateVO> listTemplates() {
        return templates;
    }

    @Override
    public Persona create(Long userId, PersonaSaveDTO dto) {
        if (!moderationService.passInput(dto.getName() + "\n" + dto.getPrompt())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "人设内容不适宜，换个说法试试");
        }
        Persona p = new Persona();
        p.setCode("u" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        p.setName(dto.getName().trim());
        p.setTagline(dto.getTagline() == null || dto.getTagline().isBlank()
                ? "你创造的角色" : dto.getTagline().trim());
        p.setAvatarKey(dto.getAvatarKey() == null || dto.getAvatarKey().isBlank()
                ? "✨" : dto.getAvatarKey().trim());
        p.setPromptEnc(cryptoService.encrypt(dto.getPrompt()));
        p.setStatus("ugc");
        p.setUserId(userId);
        p.setIsDefault(false);
        p.setSort(900);
        personaMapper.insert(p);
        log.info("ugc persona created code={} user={}", p.getCode(), userId);
        return p;
    }

    @Override
    public void update(Long userId, String code, PersonaSaveDTO dto) {
        Persona owned = requireOwned(userId, code);
        if (!moderationService.passInput(dto.getName() + "\n" + dto.getPrompt())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "人设内容不适宜，换个说法试试");
        }
        owned.setName(dto.getName().trim());
        if (dto.getTagline() != null && !dto.getTagline().isBlank()) {
            owned.setTagline(dto.getTagline().trim());
        }
        if (dto.getAvatarKey() != null && !dto.getAvatarKey().isBlank()) {
            owned.setAvatarKey(dto.getAvatarKey().trim());
        }
        owned.setPromptEnc(cryptoService.encrypt(dto.getPrompt()));
        personaMapper.updateById(owned);
    }

    @Override
    public void delete(Long userId, String code) {
        requireOwned(userId, code);
        personaMapper.deleteById(code);
        // 旧会话保留 personaCode 引用：prompt 回落默认助手，历史消息不受影响
    }

    @Override
    public void validateUsable(Long userId, String code) {
        Persona p = personaMapper.selectById(code);
        if (p == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "人格不存在");
        }
        if ("ugc".equals(p.getStatus()) && !userId.equals(p.getUserId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "不能使用该人格");
        }
    }

    @Override
    public Persona getOwnedForEdit(Long userId, String code) {
        return requireOwned(userId, code);
    }

    @Override
    public Persona findByCode(String code) {
        return personaMapper.selectById(code);
    }

    @Override
    public String getPromptPlain(String code) {
        Persona p = personaMapper.selectById(code);
        if (p == null) {
            return null;
        }
        if (p.getPromptEnc() != null && p.getPromptEnc().length > 0) {
            return cryptoService.decrypt(p.getPromptEnc());
        }
        return fileCache.get(code);
    }

    private Persona requireOwned(Long userId, String code) {
        Persona p = personaMapper.selectById(code);
        if (p == null || !"ugc".equals(p.getStatus()) || !userId.equals(p.getUserId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能修改自己创建的人格");
        }
        return p;
    }

    private String loadBundled(String code) {
        try (InputStream in = new ClassPathResource("persona/" + code + ".md").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("bundled persona {} not found, use minimal default", code);
            return "你是微光的陪伴助手，温和、真诚、说中文。";
        }
    }
}
