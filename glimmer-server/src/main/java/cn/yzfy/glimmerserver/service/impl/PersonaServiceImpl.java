package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.entity.Persona;
import cn.yzfy.glimmerserver.mapper.PersonaMapper;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.PersonaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class PersonaServiceImpl implements PersonaService {

    private final PersonaMapper personaMapper;
    private final CryptoService cryptoService;
    private final Map<String, String> fileCache = new ConcurrentHashMap<>();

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
        return p != null ? p.getName() : "顾文";
    }

    @Override
    public List<Persona> listOfficial() {
        return personaMapper.selectList(com.baomidou.mybatisplus.core.toolkit.Wrappers.<Persona>lambdaQuery()
                .eq(Persona::getStatus, "official")
                .orderByAsc(Persona::getSort));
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
