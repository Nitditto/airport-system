package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.config.JwtProvider;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.model.User;
import com.nitditto.repository.RefreshTokenRepository;
import com.nitditto.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * E2E cho luồng auth của user-service: HTTP -> Security filter -> service -> MySQL.
 * Dùng schema riêng {@code airline_user_test} (tự tạo, create-drop) để không đụng dữ liệu dev;
 * mỗi test bắt đầu và kết thúc với bảng users rỗng.
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_user_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "jwt.secret=" + AuthE2ETest.SECRET
})
@AutoConfigureMockMvc
class AuthE2ETest {

  static final String SECRET = "e2e-test-secret-e2e-test-secret-e2e-test-secret";
  private static final String PASSWORD = "Passw0rd!";

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private UserRepository userRepository;
  @Autowired
  private RefreshTokenRepository refreshTokenRepository;
  @Autowired
  private PasswordEncoder passwordEncoder;
  @Autowired
  private JwtProvider jwtProvider;

  @BeforeEach
  void cleanBefore() {
    this.refreshTokenRepository.deleteAll();
    this.userRepository.deleteAll();
  }

  @AfterEach
  void cleanAfter() {
    this.refreshTokenRepository.deleteAll();
    this.userRepository.deleteAll();
  }

  @Nested
  @DisplayName("lifecycle")
  class Lifecycle {

    @Test
    void signup_persistsUserWithHashedPassword_andReturnsJwtThatAuthenticatesProfile() throws Exception {
      // Arrange
      final String body = signupBody("alice@test.com", PASSWORD, "Alice", UserRole.ROLE_USER);

      // Act
      final String jwt = jsonField(postJson("/auth/signup", body)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.jwt").isNotEmpty())
          .andExpect(jsonPath("$.data.user.email").value("alice@test.com")), "$.data.jwt");

      // Assert — DB
      final User saved = userRepository.findByEmail("alice@test.com");
      assertThat(saved).isNotNull();
      assertThat(saved.getRole()).isEqualTo(UserRole.ROLE_USER);
      assertThat(saved.getPassword()).isNotEqualTo(PASSWORD);
      assertThat(passwordEncoder.matches(PASSWORD, saved.getPassword())).isTrue();

      // Assert — token dùng được ở endpoint cần xác thực
      mockMvc.perform(get("/api/users/profile").header("Authorization", "Bearer " + jwt))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.email").value("alice@test.com"));
    }

    @Test
    void login_returnsJwt_andRefreshesLastLogin() throws Exception {
      // Arrange
      final LocalDateTime before = LocalDateTime.of(2020, 1, 1, 0, 0);
      saveUser("bob@test.com", UserRole.ROLE_USER, before);

      // Act
      postJson("/auth/login", loginBody("bob@test.com", PASSWORD))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.jwt").isNotEmpty());

      // Assert
      assertThat(userRepository.findByEmail("bob@test.com").getLastLogin()).isAfter(before);
    }
  }

  @Nested
  @DisplayName("auth failures")
  class AuthFailures {

    @Test
    void profile_withoutToken_returns401() throws Exception {
      mockMvc.perform(get("/api/users/profile")).andExpect(status().isUnauthorized());
    }

    @Test
    void profile_withExpiredToken_returns401() throws Exception {
      final String token = rawToken("carol@test.com", UserRole.ROLE_USER, SECRET, -60_000);

      mockMvc.perform(get("/api/users/profile").header("Authorization", "Bearer " + token))
          .andExpect(status().isUnauthorized());
    }

    @Test
    void profile_withTokenSignedByOtherSecret_returns401() throws Exception {
      final String token = rawToken("carol@test.com", UserRole.ROLE_USER,
          "another-secret-another-secret-another-secret-1234", 60_000);

      mockMvc.perform(get("/api/users/profile").header("Authorization", "Bearer " + token))
          .andExpect(status().isUnauthorized());
    }

    @Test
    void listUsers_withUserRole_returns403() throws Exception {
      final User user = saveUser("dave@test.com", UserRole.ROLE_USER, null);

      mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + tokenFor(user)))
          .andExpect(status().isForbidden());
    }

    @Test
    void listUsers_withAdminRole_returns200() throws Exception {
      final User admin = saveUser("admin@test.com", UserRole.ROLE_SYSTEM_ADMIN, null);

      mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + tokenFor(admin)))
          .andExpect(status().isOk());
    }
  }

  @Nested
  @DisplayName("internal user lookup")
  class InternalLookup {

    @Test
    void batchByIds_isOpenToServicesWithoutToken_butThePublicBatchStaysProtected() throws Exception {
      final User owner = saveUser("owner@test.com", UserRole.ROLE_AIRLINE_OWNER, null);
      final String ids = "[\"%s\"]".formatted(owner.getId());

      mockMvc.perform(post("/internal/users/batch-by-ids").contentType(MediaType.APPLICATION_JSON).content(ids))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data['%s'].role".formatted(owner.getId())).value("ROLE_AIRLINE_OWNER"));
      mockMvc.perform(post("/api/users/batch-by-ids").contentType(MediaType.APPLICATION_JSON).content(ids))
          .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenVersion_isReadableByTheGateway_andUnknownUserIs404() throws Exception {
      final User user = saveUser("tv@test.com", UserRole.ROLE_USER, null);
      user.setTokenVersion(3);
      userRepository.save(user);

      mockMvc.perform(get("/internal/users/{id}/token-version", user.getId()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data").value(3));
      mockMvc.perform(get("/internal/users/{id}/token-version", UUID.randomUUID()))
          .andExpect(status().isNotFound());
    }
  }

  @Nested
  @DisplayName("user lookup by id (IDOR)")
  class UserLookupById {

    @Test
    void owner_canReadOwnProfileById() throws Exception {
      final User alice = saveUser("alice@test.com", UserRole.ROLE_USER, null);

      mockMvc.perform(get("/api/users/{id}", alice.getId()).header("Authorization", "Bearer " + tokenFor(alice)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.email").value("alice@test.com"));
    }

    @Test
    void otherUser_cannotReadSomeoneElsesProfile_returns403() throws Exception {
      final User alice = saveUser("alice@test.com", UserRole.ROLE_USER, null);
      final User mallory = saveUser("mallory@test.com", UserRole.ROLE_USER, null);

      mockMvc.perform(get("/api/users/{id}", alice.getId()).header("Authorization", "Bearer " + tokenFor(mallory)))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void airlineOwner_cannotReadCustomerProfile_returns403() throws Exception {
      final User alice = saveUser("alice@test.com", UserRole.ROLE_USER, null);
      final User owner = saveUser("owner@test.com", UserRole.ROLE_AIRLINE_OWNER, null);

      mockMvc.perform(get("/api/users/{id}", alice.getId()).header("Authorization", "Bearer " + tokenFor(owner)))
          .andExpect(status().isForbidden());
    }

    @Test
    void systemAdmin_canReadAnyProfile() throws Exception {
      final User alice = saveUser("alice@test.com", UserRole.ROLE_USER, null);
      final User admin = saveUser("admin@test.com", UserRole.ROLE_SYSTEM_ADMIN, null);

      mockMvc.perform(get("/api/users/{id}", alice.getId()).header("Authorization", "Bearer " + tokenFor(admin)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.email").value("alice@test.com"));
    }

    @Test
    void anonymous_isRejected_returns401() throws Exception {
      final User alice = saveUser("alice@test.com", UserRole.ROLE_USER, null);

      mockMvc.perform(get("/api/users/{id}", alice.getId())).andExpect(status().isUnauthorized());
    }
  }

  @Nested
  @DisplayName("validation (400)")
  class Validation {

    @Test
    void signup_withMissingEmail_returns400_andPersistsNothing() throws Exception {
      postJson("/auth/signup", "{\"password\":\"%s\",\"fullName\":\"No Email\",\"role\":\"ROLE_USER\"}"
          .formatted(PASSWORD))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false));

      assertThat(userRepository.count()).isZero();
    }

    @Test
    void signup_withInvalidEmailFormat_returns400() throws Exception {
      postJson("/auth/signup", signupBody("not-an-email", PASSWORD, "Bad Email", UserRole.ROLE_USER))
          .andExpect(status().isBadRequest());

      assertThat(userRepository.count()).isZero();
    }

    @Test
    void signup_withBlankPassword_returns400() throws Exception {
      postJson("/auth/signup", signupBody("erin@test.com", " ", "Erin", UserRole.ROLE_USER))
          .andExpect(status().isBadRequest());

      assertThat(userRepository.findByEmail("erin@test.com")).isNull();
    }

    @Test
    void signup_withoutRole_createsCustomerAccount() throws Exception {
      postJson("/auth/signup",
          "{\"email\":\"frank@test.com\",\"password\":\"%s\",\"fullName\":\"Frank\"}".formatted(PASSWORD))
          .andExpect(status().isOk());

      assertThat(userRepository.findByEmail("frank@test.com").getRole()).isEqualTo(UserRole.ROLE_USER);
    }

    @Test
    void login_withBlankCredentials_returns400() throws Exception {
      postJson("/auth/login", "{}").andExpect(status().isBadRequest());
    }

    @Test
    void signup_withMalformedJson_returns400() throws Exception {
      postJson("/auth/signup", "{not json").andExpect(status().isBadRequest());
    }
  }

  @Nested
  @DisplayName("business errors")
  class BusinessErrors {

    @Test
    void signup_withDuplicateEmail_returns400_andKeepsSingleRow() throws Exception {
      saveUser("grace@test.com", UserRole.ROLE_USER, null);

      postJson("/auth/signup", signupBody("grace@test.com", PASSWORD, "Grace Again", UserRole.ROLE_USER))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.message").value("Email already registered"));

      assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void signup_asSystemAdmin_returns400_andPersistsNothing() throws Exception {
      postJson("/auth/signup", signupBody("root@test.com", PASSWORD, "Root", UserRole.ROLE_SYSTEM_ADMIN))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.message").value("Public sign-up can only create customer accounts"));

      assertThat(userRepository.findByEmail("root@test.com")).isNull();
    }

    @Test
    void signup_asAirlineOwner_returns400_andPersistsNothing() throws Exception {
      postJson("/auth/signup", signupBody("owner2@test.com", PASSWORD, "Owner", UserRole.ROLE_AIRLINE_OWNER))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.message").value("Public sign-up can only create customer accounts"));

      assertThat(userRepository.findByEmail("owner2@test.com")).isNull();
    }

    // Sai mật khẩu và email không tồn tại phải trả y hệt nhau, nếu không sẽ dò được email đã đăng ký.
    @Test
    void login_withWrongPassword_returns401_withGenericMessage() throws Exception {
      saveUser("heidi@test.com", UserRole.ROLE_USER, null);

      postJson("/auth/login", loginBody("heidi@test.com", "wrong-password"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void login_afterFiveWrongPasswords_returns429_evenWithTheRightOne() throws Exception {
      saveUser("brute@test.com", UserRole.ROLE_USER, null);
      for (int i = 0; i < 5; i++) {
        postJson("/auth/login", loginBody("brute@test.com", "wrong-password")).andExpect(status().isUnauthorized());
      }

      postJson("/auth/login", loginBody("brute@test.com", PASSWORD)).andExpect(status().isTooManyRequests());
    }

    @Test
    void login_withUnknownEmail_returnsTheSame401_asAWrongPassword() throws Exception {
      postJson("/auth/login", loginBody("ghost@test.com", PASSWORD))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void getUserById_withUnknownId_returns404() throws Exception {
      final User admin = saveUser("admin@test.com", UserRole.ROLE_SYSTEM_ADMIN, null);

      mockMvc.perform(get("/api/users/{id}", UUID.randomUUID())
              .header("Authorization", "Bearer " + tokenFor(admin)))
          .andExpect(status().isNotFound());
    }
  }

  @Nested
  @DisplayName("refresh token")
  class RefreshTokens {

    @Test
    void refresh_rotatesToken_andOldOneIsDead_andReuseRevokesEverySession() throws Exception {
      saveUser("rot@test.com", UserRole.ROLE_USER, null);
      final String first = loginRefreshToken("rot@test.com");

      final ResultActions refreshed = postJson("/auth/refresh", refreshBody(first)).andExpect(status().isOk())
          .andExpect(jsonPath("$.data.jwt").isNotEmpty());
      final String second = jsonField(refreshed, "$.data.refreshToken");
      assertThat(second).isNotEqualTo(first);

      // dùng lại token cũ = nghi bị đánh cắp: 401 và token mới cũng bị thu hồi
      postJson("/auth/refresh", refreshBody(first)).andExpect(status().isUnauthorized());
      postJson("/auth/refresh", refreshBody(second)).andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_storesOnlyAHashOfTheToken() throws Exception {
      saveUser("hash@test.com", UserRole.ROLE_USER, null);
      final String raw = loginRefreshToken("hash@test.com");

      assertThat(refreshTokenRepository.findAll()).allSatisfy(t -> assertThat(t.getTokenHash()).isNotEqualTo(raw));
    }

    @Test
    void refresh_withUnknownToken_returns401() throws Exception {
      postJson("/auth/refresh", refreshBody("not-a-real-token")).andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_afterAdminLocksUser_returns401() throws Exception {
      final User user = saveUser("victim@test.com", UserRole.ROLE_USER, null);
      final String refresh = loginRefreshToken("victim@test.com");
      final User admin = saveUser("admin@test.com", UserRole.ROLE_SYSTEM_ADMIN, null);
      mockMvc.perform(patch("/api/users/{id}/status", user.getId())
          .header("Authorization", "Bearer " + tokenFor(admin)).header("X-User-Id", admin.getId())
          .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"LOCKED\"}")).andExpect(status().isOk());

      postJson("/auth/refresh", refreshBody(refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_afterRoleChange_issuesNewRoleInJwt() throws Exception {
      final User user = saveUser("promo@test.com", UserRole.ROLE_USER, null);
      final String refresh = loginRefreshToken("promo@test.com");
      user.setRole(UserRole.ROLE_AIRLINE_OWNER);
      userRepository.save(user);

      final String jwt = jsonField(postJson("/auth/refresh", refreshBody(refresh)).andExpect(status().isOk()),
          "$.data.jwt");

      assertThat(jwtProvider.parseClaims(jwt).get("authorities", String.class)).isEqualTo("ROLE_AIRLINE_OWNER");
    }

    @Test
    void logout_revokesToken_andIsIdempotent() throws Exception {
      saveUser("out@test.com", UserRole.ROLE_USER, null);
      final String refresh = loginRefreshToken("out@test.com");

      postJson("/auth/logout", refreshBody(refresh)).andExpect(status().isNoContent());
      postJson("/auth/logout", refreshBody(refresh)).andExpect(status().isNoContent());
      postJson("/auth/logout", refreshBody("unknown")).andExpect(status().isNoContent());
      postJson("/auth/refresh", refreshBody(refresh)).andExpect(status().isUnauthorized());
    }

    private String loginRefreshToken(final String email) throws Exception {
      return jsonField(postJson("/auth/login", loginBody(email, PASSWORD)).andExpect(status().isOk()),
          "$.data.refreshToken");
    }

    private String refreshBody(final String token) {
      return "{\"refreshToken\":\"%s\"}".formatted(token);
    }
  }

  @Nested
  @DisplayName("account status")
  class AccountStatus {

    @Test
    void lockedUser_withCorrectPassword_getsForbidden_butWrongPasswordStillGetsTheGeneric401() throws Exception {
      final User user = saveUser("locked@test.com", UserRole.ROLE_USER, null);
      user.setStatus(UserStatus.LOCKED);
      userRepository.save(user);

      postJson("/auth/login", loginBody("locked@test.com", PASSWORD))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.message").value("Account is locked"));
      postJson("/auth/login", loginBody("locked@test.com", "wrong-Passw0rd!"))
          .andExpect(status().isUnauthorized());
    }

    @Test
    void login_embedsTokenVersionClaim() throws Exception {
      final User user = saveUser("tv@test.com", UserRole.ROLE_USER, null);
      user.setTokenVersion(3);
      userRepository.save(user);

      final String jwt = jsonField(postJson("/auth/login", loginBody("tv@test.com", PASSWORD))
          .andExpect(status().isOk()), "$.data.jwt");

      assertThat(jwtProvider.parseClaims(jwt).get("tv", Integer.class)).isEqualTo(3);
    }

    @Test
    void admin_locksUser_andTokenVersionIncreases() throws Exception {
      final User admin = saveUser("admin@test.com", UserRole.ROLE_SYSTEM_ADMIN, null);
      final User target = saveUser("target@test.com", UserRole.ROLE_USER, null);

      patchStatus(admin, target.getId(), "LOCKED").andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("LOCKED"));

      final User saved = userRepository.findByEmail("target@test.com");
      assertThat(saved.getStatus()).isEqualTo(UserStatus.LOCKED);
      assertThat(saved.getTokenVersion()).isEqualTo(1);
      patchStatus(admin, target.getId(), "ACTIVE").andExpect(status().isOk());
      assertThat(userRepository.findByEmail("target@test.com").getTokenVersion()).isEqualTo(1);
    }

    @Test
    void admin_cannotLockThemself() throws Exception {
      final User admin = saveUser("admin@test.com", UserRole.ROLE_SYSTEM_ADMIN, null);

      patchStatus(admin, admin.getId(), "LOCKED").andExpect(status().isBadRequest());
      assertThat(userRepository.findByEmail("admin@test.com").getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void nonAdmin_cannotChangeStatus() throws Exception {
      final User user = saveUser("user@test.com", UserRole.ROLE_USER, null);
      final User target = saveUser("target@test.com", UserRole.ROLE_USER, null);

      patchStatus(user, target.getId(), "LOCKED").andExpect(status().isForbidden());
    }

    private ResultActions patchStatus(final User actor, final UUID targetId, final String status) throws Exception {
      return mockMvc.perform(patch("/api/users/{id}/status", targetId)
          .header("Authorization", "Bearer " + tokenFor(actor)).header("X-User-Id", actor.getId())
          .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"%s\"}".formatted(status)));
    }
  }

  private ResultActions postJson(final String path, final String body) throws Exception {
    return this.mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private static String jsonField(final ResultActions actions, final String path) throws Exception {
    final String content = actions.andReturn().getResponse().getContentAsString();
    return com.jayway.jsonpath.JsonPath.read(content, path);
  }

  private static String signupBody(final String email, final String password, final String fullName,
      final UserRole role) {
    return "{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"%s\",\"role\":\"%s\"}"
        .formatted(email, password, fullName, role);
  }

  private static String loginBody(final String email, final String password) {
    return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
  }

  private User saveUser(final String email, final UserRole role, final LocalDateTime lastLogin) {
    return this.userRepository.save(User.builder()
        .email(email)
        .password(this.passwordEncoder.encode(PASSWORD))
        .fullName("E2E " + email)
        .role(role)
        .lastLogin(lastLogin)
        .build());
  }

  private String tokenFor(final User user) {
    return this.jwtProvider.generateToken(
        new UsernamePasswordAuthenticationToken(user.getEmail(), null,
            List.of(new SimpleGrantedAuthority(user.getRole().toString()))),
        user.getId(), user.getTokenVersion(), user.getAirlineId());
  }

  private String rawToken(final String email, final UserRole role, final String secret,
      final long ttlMillis) {
    final long now = System.currentTimeMillis();
    return Jwts.builder()
        .issuedAt(new Date(now - 120_000))
        .expiration(new Date(now + ttlMillis))
        .claim("email", email)
        .claim("authorities", role.toString())
        .claim("userId", UUID.randomUUID().toString())
        .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }
}
