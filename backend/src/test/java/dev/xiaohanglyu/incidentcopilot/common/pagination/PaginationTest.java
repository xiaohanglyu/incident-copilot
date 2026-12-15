package dev.xiaohanglyu.incidentcopilot.common.pagination;

import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaginationTest {

    @Test
    void defaultsToTheFirstPageOfTen() {
        PageQuery page = PageQuery.from(Map.of(), Set.of());

        assertThat(page).isEqualTo(new PageQuery(0, 10));
        assertThat(page.offset()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 10, 100 })
    void acceptsPageSizesFromOneToOneHundred(int size) {
        assertThat(PageQuery.from(Map.of("size", String.valueOf(size)), Set.of()).size()).isEqualTo(size);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "101", "-1", "ten", "" })
    void rejectsAPageSizeOutsideOneToOneHundred(String size) {
        assertInvalid(() -> PageQuery.from(Map.of("size", size), Set.of()), "INVALID_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = { "-1", "first", "99999999999" })
    void rejectsAPageThatIsNotAZeroOrPositiveInteger(String page) {
        assertInvalid(() -> PageQuery.from(Map.of("page", page), Set.of()), "INVALID_REQUEST");
    }

    @Test
    void computesTheOffsetWithoutOverflow() {
        assertThat(PageQuery.from(Map.of("page", String.valueOf(Integer.MAX_VALUE), "size", "100"), Set.of()).offset())
                .isEqualTo(Integer.MAX_VALUE * 100L);
    }

    @Test
    void rejectsAQueryParameterTheEndpointDoesNotName() {
        assertInvalid(() -> PageQuery.from(Map.of("name", "x"), Set.of("email")), "INVALID_REQUEST");
        assertThat(PageQuery.from(Map.of("email", "x"), Set.of("email"))).isEqualTo(new PageQuery(0, 10));
    }

    @Test
    void returnsAnEmptyPageWithTotalsPastTheEnd() {
        PageResponse<String> page = PageResponse.slice(List.of("a", "b", "c"), new PageQuery(5, 2));

        assertThat(page.content()).isEmpty();
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.totalPages()).isEqualTo(2);
    }

    @Test
    void slicesAPageAndCountsAllPages() {
        PageResponse<String> page = PageResponse.slice(List.of("a", "b", "c"), new PageQuery(1, 2));

        assertThat(page.content()).containsExactly("c");
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(PageResponse.slice(List.of(), new PageQuery(0, 10)).totalPages()).isZero();
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(exception.code()).isEqualTo(code);
        });
    }
}
