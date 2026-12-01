package pe.edu.upc.legalai;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import pe.edu.upc.legalai.controllers.*;
import pe.edu.upc.legalai.dtos.request.*;
import pe.edu.upc.legalai.entities.*;
import pe.edu.upc.legalai.exceptions.GlobalExceptionHandler;
import pe.edu.upc.legalai.repositories.*;
import pe.edu.upc.legalai.securities.*;
import pe.edu.upc.legalai.servicesimplements.*;
import pe.edu.upc.legalai.servicesinterfaces.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pe.edu.upc.legalai.UsuarioAdministracionServiceTest.*;

class UsuarioAdministracionSecurityTest {
    @Configuration @EnableWebMvc
    @Import({CorsConfig.class, WebSecurityConfig.class, JwtRequestFilter.class, UsuarioDetailsService.class,
            UsuarioController.class, AuthController.class, UsuarioServiceImplement.class, AuthServiceImpl.class,
            GlobalExceptionHandler.class, RolServiceImplement.class})
    static class Config {
        @Bean IUsuarioRepository users() { return mock(IUsuarioRepository.class); }
        @Bean IRolRepository roles() { return mock(IRolRepository.class); }
        @Bean AuditLogService audit() { return mock(AuditLogService.class); }
        @Bean JwtTokenUtil tokens() {
            return new JwtTokenUtil("test-only-secret-32-bytes-minimum-123456", 60000, new tools.jackson.databind.ObjectMapper());
        }
        @Bean JwtAuthenticationEntryPoint entryPoint() {
            return new JwtAuthenticationEntryPoint(new tools.jackson.databind.ObjectMapper());
        }
    }
    AnnotationConfigWebApplicationContext context;
    MockMvc mvc;
    IUsuarioRepository users;
    IRolRepository roles;
    Usuario actor, target;
    Rol admin, lawyer;
    String token, targetToken;
    static final String CREATE = """
            {"fullName":"Ana Perez","email":"ana@example.com","password":"ClaveEjemplo123","roleId":2}
            """;
    @BeforeEach void setup() {
        context = new AnnotationConfigWebApplicationContext(); context.setServletContext(new MockServletContext());
        context.register(Config.class); context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        users = context.getBean(IUsuarioRepository.class); roles = context.getBean(IRolRepository.class);
        admin = role(1, "ADMIN"); lawyer = role(2, "LAWYER"); actor = user(1, admin); target = user(2, admin);
        when(users.findByEmail(actor.getEmail())).thenReturn(Optional.of(actor));
        when(users.findByEmail(target.getEmail())).thenReturn(Optional.of(target));
        when(users.findByIdForUpdate(2L)).thenReturn(Optional.of(target));
        when(users.countByRolNameAndStatus("ADMIN", "ACTIVE")).thenReturn(2L);
        when(roles.findByNameForUpdate("ADMIN")).thenReturn(Optional.of(admin));
        when(roles.findByIdForUpdate(2L)).thenReturn(Optional.of(lawyer));
        when(users.saveAndFlush(any())).thenAnswer(inv -> {
            Usuario u = inv.getArgument(0); if (u.getUserId() == null) u.setUserId(10L); return u;
        });
        token = context.getBean(JwtTokenUtil.class).generateToken(actor.getEmail());
        targetToken = context.getBean(JwtTokenUtil.class).generateToken(target.getEmail());
    }
    @AfterEach void close() { SecurityContextHolder.clearContext(); context.close(); }
    @Test void creaCon201SinCredencialesNiJwt() throws Exception {
        mvc.perform(post("/api/users").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.userId").value(10))
                .andExpect(jsonPath("$.roleName").value("LAWYER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }
    @Test void jwtExistenteUsaRolNuevoEnSiguientePeticion() throws Exception {
        mvc.perform(get("/api/users").header("Authorization", "Bearer " + targetToken)).andExpect(status().isOk());
        mvc.perform(patch("/api/users/2/role").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roleId\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.roleName").value("LAWYER"));
        mvc.perform(post("/api/users").header("Authorization", "Bearer " + targetToken)
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + targetToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.roleName").value("LAWYER"));
    }
    @Test void rutasRechazanAnonimoYLawyer() throws Exception {
        mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON).content(CREATE)).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/users/2/role").contentType(MediaType.APPLICATION_JSON).content("{\"roleId\":2}"))
                .andExpect(status().isUnauthorized());
        actor.setRol(lawyer);
        mvc.perform(post("/api/users").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(CREATE)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/users/2/role").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roleId\":2}")).andExpect(status().isForbidden());
        verify(users, never()).saveAndFlush(any());
    }
    @Test void seguridadDeServicioNoDependeDelControlador() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                actor.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_LAWYER"))));
        IUsuarioService service = context.getBean(IUsuarioService.class);
        assertThrows(AccessDeniedException.class, () -> service.registrar(new UsuarioCreateRequestDTO("Ana", "a@b.com", "12345678", 2L)));
        assertThrows(AccessDeniedException.class, () -> service.cambiarRol(2L, new UsuarioRoleUpdateRequestDTO(2L)));
        assertThrows(AccessDeniedException.class, () -> context.getBean(IRolService.class).listar());
        verifyNoInteractions(roles);
    }
    @ParameterizedTest @ValueSource(strings = {"", "short", "        "})
    void validaContrasena(String password) throws Exception {
        mvc.perform(post("/api/users").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(CREATE.replace("ClaveEjemplo123", password)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        verify(users, never()).saveAndFlush(any());
    }
    @Test void rechazaLimiteUtf8YCamposAdicionales() throws Exception {
        for (String body : List.of(CREATE.replace("ClaveEjemplo123", "é".repeat(37)),
                CREATE.replace("\"roleId\":2", "\"roleId\":0"),
                CREATE.replace("\"roleId\":2", "\"roleId\":null"),
                CREATE.replace("\"roleId\":2", "\"roleId\":2,\"status\":\"INACTIVE\""),
                CREATE.replace("ana@example.com", "invalid"), CREATE.replace("Ana Perez", " "))) {
            mvc.perform(post("/api/users").header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/api/users/2/role").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roleId\":2,\"email\":\"otro@example.com\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/users/2").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Ana\",\"email\":\"user2@example.com\",\"roleId\":2}"))
                .andExpect(status().isBadRequest());
        verify(users, never()).saveAndFlush(any());
    }
    @Test void registroPublicoRechazaPrivilegiosYLoginSigueFuncionando() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isBadRequest());
        actor.setPasswordHash(context.getBean(org.springframework.security.crypto.password.PasswordEncoder.class).encode("ClaveEjemplo123"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"user1@example.com\",\"password\":\"ClaveEjemplo123\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isString());
    }
    @Test void erroresConservanFormato() throws Exception {
        when(users.existsByEmailIgnoreCase("ana@example.com")).thenReturn(true);
        mvc.perform(post("/api/users").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.path").value("/api/users"));
        mvc.perform(patch("/api/users/2/role").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roleId\":99}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
    }
}
