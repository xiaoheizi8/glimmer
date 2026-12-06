package cn.yzfy.glimmerserver.unit;

import cn.yzfy.glimmerserver.common.util.BeanCopyUtils;
import cn.yzfy.glimmerserver.entity.AppUser;
import cn.yzfy.glimmerserver.vo.UserVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BeanCopyUtilsTest {

    @Test
    void shallowCopyFields() {
        AppUser u = new AppUser();
        u.setId(1L);
        u.setEmail("a@b.c");
        u.setNickname("光");
        u.setPasswordHash("SHOULD-NOT-BE-VO");   // VO 无此字段，天然不穿透

        UserVO vo = BeanCopyUtils.copy(u, UserVO.class);
        assertEquals(1L, vo.getId());
        assertEquals("a@b.c", vo.getEmail());
        assertEquals("光", vo.getNickname());
    }

    @Test
    void nullSafeAndList() {
        assertNull(BeanCopyUtils.copy(null, UserVO.class));
        AppUser u = new AppUser();
        u.setId(2L);
        List<UserVO> vos = BeanCopyUtils.copyList(List.of(u), UserVO.class);
        assertEquals(2L, vos.get(0).getId());
    }
}
