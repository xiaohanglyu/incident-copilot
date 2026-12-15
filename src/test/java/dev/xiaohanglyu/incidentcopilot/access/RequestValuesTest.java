package dev.xiaohanglyu.incidentcopilot.access;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.platform.web.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pagination, role, status, name, and sort values, with the 400 codes of spec 003. */
class RequestValuesTest {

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

    @Test
    void acceptsDistinctRolesOfTheRequestedScope() {
        assertThat(RequestValues.roles(List.of("STAKEHOLDER", "PROJECT_OWNER"), RoleScope.PROJECT, false))
                .containsExactlyInAnyOrder(Role.STAKEHOLDER, Role.PROJECT_OWNER);
        assertThat(RequestValues.roles(List.of(), RoleScope.GLOBAL, true)).isEmpty();
    }

    @Test
    void namesTheProblemWithARoleList() {
        assertInvalid(() -> RequestValues.roles(List.of("SUPERUSER"), RoleScope.GLOBAL, true), "INVALID_ROLE");
        assertInvalid(() -> RequestValues.roles(List.of("admin"), RoleScope.GLOBAL, true), "INVALID_ROLE");
        assertInvalid(() -> RequestValues.roles(List.of("PROJECT_OWNER"), RoleScope.GLOBAL, true),
                "INVALID_ROLE_SCOPE");
        assertInvalid(() -> RequestValues.roles(List.of("ADMIN"), RoleScope.PROJECT, false), "INVALID_ROLE_SCOPE");
        assertInvalid(() -> RequestValues.roles(List.of("STAKEHOLDER", "STAKEHOLDER"), RoleScope.PROJECT, false),
                "INVALID_REQUEST");
        assertInvalid(() -> RequestValues.roles(List.of(), RoleScope.PROJECT, false), "INVALID_REQUEST");
        assertInvalid(() -> RequestValues.roles(null, RoleScope.GLOBAL, true), "INVALID_REQUEST");
        assertInvalid(() -> RequestValues.roles(Arrays.asList((String) null), RoleScope.GLOBAL, true),
                "INVALID_REQUEST");
    }

    @Test
    void acceptsOnlyTheTwoExactStatuses() {
        assertThat(RequestValues.status("DISABLED")).isEqualTo(AccountStatus.DISABLED);
        assertInvalid(() -> RequestValues.status("disabled"), "INVALID_REQUEST");
        assertInvalid(() -> RequestValues.status(null), "INVALID_REQUEST");
    }

    @Test
    void trimsAProjectNameAndLimitsItToOneHundredCharacters() {
        assertThat(RequestValues.projectName("  Commerce ")).isEqualTo("Commerce");
        assertThat(RequestValues.projectName("x".repeat(100))).hasSize(100);
        assertInvalid(() -> RequestValues.projectName("x".repeat(101)), "INVALID_REQUEST");
        assertInvalid(() -> RequestValues.projectName("   "), "INVALID_REQUEST");
        assertInvalid(() -> RequestValues.projectName(null), "INVALID_REQUEST");
        assertThat(RequestValues.description("  ")).isNull();
    }

    @Test
    void sortsUsersByCreationNewestFirstByDefault() {
        assertThat(UserSearch.Sort.parse(null).orderBy()).isEqualTo("u.created_at DESC");
        assertThat(UserSearch.Sort.parse("displayName").orderBy()).isEqualTo("u.display_name ASC");
        assertThat(UserSearch.Sort.parse("lastLoginAt,desc").orderBy()).isEqualTo("u.last_login_at DESC");
        assertThat(UserSearch.Sort.parse("createdAt,ASC").orderBy()).isEqualTo("u.created_at ASC");
    }

    @ParameterizedTest
    @ValueSource(strings = { "email", "createdAt,up", "createdAt,asc,id", "u.id; DROP TABLE users", "" })
    void rejectsAnUnsupportedSort(String sort) {
        assertInvalid(() -> UserSearch.Sort.parse(sort), "INVALID_REQUEST");
    }

    @Test
    void rejectsAnInvalidSearchFilter() {
        assertInvalid(() -> UserSearch.from(Map.of("id", "not-a-uuid")), "INVALID_REQUEST");
        assertInvalid(() -> UserSearch.from(Map.of("role", "OWNER")), "INVALID_ROLE");
        assertInvalid(() -> UserSearch.from(Map.of("status", "LOCKED")), "INVALID_REQUEST");
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(exception.code()).isEqualTo(code);
        });
    }
}
