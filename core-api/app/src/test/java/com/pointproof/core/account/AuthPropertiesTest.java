package com.pointproof.core.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AuthPropertiesTest {

    private static AuthProperties demo(String email, String code) {
        return new AuthProperties("s", null, null, null, null, null, null, null, null, email, code);
    }

    @Test
    void theDemoIsOffByDefaultAndForEveryOtherAddress() {
        assertThat(demo(null, null).demoCodeFor("")).isNull();
        assertThat(demo("", "").demoCodeFor("asha@example.com")).isNull();
        assertThat(demo("demo@x.example", "424242").demoCodeFor("asha@example.com")).isNull();
        assertThat(demo("Demo@x.example ", "424242").demoCodeFor("demo@x.example")).isEqualTo("424242");
    }

    @Test
    void halfADemoSettingStopsTheApp() {
        assertThatThrownBy(() -> demo("demo@x.example", "")).hasMessageContaining("both");
        assertThatThrownBy(() -> demo("", "424242")).hasMessageContaining("both");
        assertThatThrownBy(() -> demo("demo@x.example", "42")).hasMessageContaining("6 digits");
    }
}
