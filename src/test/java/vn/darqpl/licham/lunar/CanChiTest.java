package vn.darqpl.licham.lunar;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CanChiTest {

    @Test
    void yearLabels() {
        assertThat(CanChi.year(1945)).isEqualTo("Ất Dậu");
        assertThat(CanChi.year(2024)).isEqualTo("Giáp Thìn");
        assertThat(CanChi.year(2025)).isEqualTo("Ất Tỵ");
        assertThat(CanChi.year(2026)).isEqualTo("Bính Ngọ");
        assertThat(CanChi.year(2027)).isEqualTo("Đinh Mùi");
    }

    @Test
    void monthLabels() {
        // 2 September 1945 was in month 7 of Ất Dậu: Giáp Thân.
        assertThat(CanChi.month(7, 1945)).isEqualTo("Giáp Thân");
        // Month 11 of a Bính year is Canh Tý.
        assertThat(CanChi.month(11, 2026)).isEqualTo("Canh Tý");
    }

    @Test
    void dayLabels() {
        // Well-documented: 2 September 1945 was a Giáp Tuất day.
        assertThat(CanChi.day(LocalDate.of(1945, 9, 2))).isEqualTo("Giáp Tuất");
        // Days advance through the 60-term cycle.
        assertThat(CanChi.day(LocalDate.of(1945, 9, 3))).isEqualTo("Ất Hợi");
        assertThat(CanChi.day(LocalDate.of(2026, 12, 31))).isEqualTo("Kỷ Mão");
    }
}
