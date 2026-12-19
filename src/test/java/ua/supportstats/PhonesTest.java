package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ua.supportstats.service.Phones;

class PhonesTest {
    @Test
    void normalizesUkrainianNumbers() {
        assertThat(Phones.normalize("067 123-45-67")).isEqualTo("380671234567");
        assertThat(Phones.normalize("+38 (067) 123 45 67")).isEqualTo("380671234567");
        assertThat(Phones.normalize(671234567)).isEqualTo("380671234567");
        assertThat(Phones.normalize(380671234567.0)).isEqualTo("380671234567");
        assertThat(Phones.normalize(null)).isEmpty();
        assertThat(Phones.pretty("380671234567")).isEqualTo("+380 67 123 45 67");
    }
}
