package cn.yzfy.glimmerserver.persona;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.dto.PersonaSaveDTO;
import cn.yzfy.glimmerserver.entity.Persona;
import cn.yzfy.glimmerserver.mapper.PersonaMapper;
import cn.yzfy.glimmerserver.service.ContentModerationService;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.impl.PersonaServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UGC 人格所有权与装配逻辑（mapper 打桩，不触库）。 */
@ExtendWith(MockitoExtension.class)
class PersonaOwnershipTest {

    @Mock PersonaMapper mapper;
    @Mock CryptoService crypto;
    @Mock ContentModerationService moderation;

    PersonaServiceImpl svc;

    @BeforeEach
    void setUp() {
        svc = new PersonaServiceImpl(mapper, crypto, moderation);
    }

    private PersonaSaveDTO dto() {
        PersonaSaveDTO d = new PersonaSaveDTO();
        d.setName("小猫");
        d.setTagline("测试");
        d.setPrompt("你是一只猫，说话带喵，陪伴感强。");
        d.setAvatarKey("🐱");
        return d;
    }

    private Persona existing(String status, Long owner) {
        Persona p = new Persona();
        p.setCode("x1");
        p.setStatus(status);
        p.setUserId(owner);
        return p;
    }

    @Test
    void createPersistsUgcWithEncryptedPrompt() {
        when(moderation.passInput(anyString())).thenReturn(true);
        when(crypto.encrypt(anyString())).thenReturn("cipher".getBytes(StandardCharsets.UTF_8));

        Persona p = svc.create(7L, dto());

        assertThat(p.getCode()).startsWith("u").hasSizeLessThanOrEqualTo(32);
        assertThat(p.getStatus()).isEqualTo("ugc");
        assertThat(p.getUserId()).isEqualTo(7L);
        assertThat(p.getIsDefault()).isFalse();
        ArgumentCaptor<Persona> cap = ArgumentCaptor.forClass(Persona.class);
        verify(mapper).insert(cap.capture());
        assertThat(cap.getValue().getPromptEnc()).isNotEmpty();
    }

    @Test
    void createRejectsUnmoderatedContent() {
        when(moderation.passInput(anyString())).thenReturn(false);
        assertThatThrownBy(() -> svc.create(7L, dto()))
                .isInstanceOf(BizException.class);
        verify(mapper, never()).insert(any(Persona.class));
    }

    @Test
    void updateRejectsOthersPersona() {
        when(mapper.selectById("x1")).thenReturn(existing("ugc", 99L));
        assertThatThrownBy(() -> svc.update(7L, "x1", dto()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("自己");
    }

    @Test
    void deleteRejectsOfficial() {
        when(mapper.selectById("listener")).thenReturn(existing("official", null));
        assertThatThrownBy(() -> svc.delete(7L, "listener"))
                .isInstanceOf(BizException.class);
        verify(mapper, never()).deleteById(anyString());
    }

    @Test
    void validateUsableAllowsOwnUgcAndOfficialOnly() {
        when(mapper.selectById("x1")).thenReturn(existing("ugc", 7L));
        svc.validateUsable(7L, "x1");   // 不抛即通过

        when(mapper.selectById("x2")).thenReturn(existing("ugc", 8L));
        assertThatThrownBy(() -> svc.validateUsable(7L, "x2"))
                .isInstanceOf(BizException.class);

        when(mapper.selectById("ghost")).thenReturn(null);
        assertThatThrownBy(() -> svc.validateUsable(7L, "ghost"))
                .isInstanceOf(BizException.class);
    }

    @Test
    void promptPlainDecryptsUgc() {
        Persona p = existing("ugc", 7L);
        p.setPromptEnc("cipher".getBytes(StandardCharsets.UTF_8));
        when(mapper.selectById("x1")).thenReturn(p);
        when(crypto.decrypt(any())).thenReturn("你是一只猫");
        assertThat(svc.getPromptPlain("x1")).isEqualTo("你是一只猫");
    }
}
