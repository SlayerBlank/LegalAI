package pe.edu.upc.legalai;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.access.AccessDeniedException;
import pe.edu.upc.legalai.dtos.request.*;
import pe.edu.upc.legalai.entities.*;
import pe.edu.upc.legalai.exceptions.*;
import pe.edu.upc.legalai.repositories.*;
import pe.edu.upc.legalai.servicesimplements.UsuarioServiceImplement;
import pe.edu.upc.legalai.servicesinterfaces.AuditLogService;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UsuarioAdministracionServiceTest {
    IUsuarioRepository users;
    IRolRepository roles;
    AuditLogService audit;
    UsuarioServiceImplement service;
    Usuario actor;
    Rol admin;
    final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    static Rol role(long id, String name) {
        Rol rol = new Rol(); rol.setRoleId(id); rol.setName(name); return rol;
    }
    static Usuario user(long id, Rol role) {
        Usuario u = new Usuario(); u.setUserId(id); u.setRol(role); u.setEmail("user" + id + "@example.com");
        u.setFullName("Nombre " + id); u.setPasswordHash("original-hash"); u.setStatus("ACTIVE"); return u;
    }
    @BeforeEach void setup() {
        users = mock(IUsuarioRepository.class); roles = mock(IRolRepository.class); audit = mock(AuditLogService.class);
        service = new UsuarioServiceImplement(users, roles, encoder, audit);
        admin = role(1, "ADMIN"); actor = user(1, admin);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                actor.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(roles.findByNameForUpdate("ADMIN")).thenReturn(Optional.of(admin));
        when(users.findByEmail(actor.getEmail())).thenReturn(Optional.of(actor));
        when(users.saveAndFlush(any())).thenAnswer(inv -> {
            Usuario u = inv.getArgument(0); if (u.getUserId() == null) u.setUserId(10L); return u;
        });
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    UsuarioCreateRequestDTO request(long roleId) {
        return new UsuarioCreateRequestDTO(" Ana Perez ", "ANA@Example.com", "ClaveEjemplo123", roleId);
    }
    @ParameterizedTest @ValueSource(strings = {"ADMIN", "LAWYER", "REVIEWER"})
    void creaConCualquierRolExistenteSinCambiarSesion(String name) {
        Rol rol = role(2, name); when(roles.findByIdForUpdate(2L)).thenReturn(Optional.of(rol));
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        var response = service.registrar(request(2));
        var captor = org.mockito.ArgumentCaptor.forClass(Usuario.class);
        verify(users).saveAndFlush(captor.capture());
        assertEquals("ana@example.com", response.getEmail());
        assertEquals("Ana Perez", response.getFullName());
        assertEquals(name, response.getRoleName()); assertEquals("ACTIVE", response.getStatus());
        assertTrue(encoder.matches("ClaveEjemplo123", captor.getValue().getPasswordHash()));
        assertSame(authentication, SecurityContextHolder.getContext().getAuthentication());
        verify(audit).registrar(actor, "CREATE_USER", "Usuario", 10L, "Usuario creado con roleId=2");
    }
    @Test void rechazaCorreoExistenteIncluyendoInactivos() {
        when(users.existsByEmailIgnoreCase("ana@example.com")).thenReturn(true);
        assertThrows(DuplicateResourceException.class, () -> service.registrar(request(2)));
        verify(users, never()).saveAndFlush(any()); verifyNoInteractions(audit);
    }
    @Test void rechazaRolInexistenteAlCrear() {
        assertThrows(ResourceNotFoundException.class, () -> service.registrar(request(99)));
        verify(users, never()).saveAndFlush(any());
    }
    @Test void rechazaMasDe72BytesUtf8() {
        assertThrows(BadRequestException.class, () -> service.registrar(
                new UsuarioCreateRequestDTO("Ana", "ana@example.com", "é".repeat(37), 2L)));
        verifyNoInteractions(users, roles, audit);
    }
    @Test void cambiaSoloRolYAuditaInclusoUsuarioInactivo() {
        Usuario target = user(2, role(2, "LAWYER")); target.setStatus("INACTIVE");
        Rol reviewer = role(3, "REVIEWER");
        when(roles.findByIdForUpdate(3L)).thenReturn(Optional.of(reviewer));
        when(users.findByIdForUpdate(2L)).thenReturn(Optional.of(target));
        var response = service.cambiarRol(2L, new UsuarioRoleUpdateRequestDTO(3L));
        assertSame(reviewer, target.getRol()); assertEquals("INACTIVE", response.getStatus());
        assertEquals("original-hash", target.getPasswordHash()); assertEquals("user2@example.com", response.getEmail());
        assertEquals("Nombre 2", response.getFullName());
        verify(audit).registrar(actor, "CHANGE_USER_ROLE", "Usuario", 2L, "roleId anterior=2; roleId nuevo=3");
        var order = inOrder(roles, users);
        order.verify(roles).findByNameForUpdate("ADMIN");
        order.verify(users).findByEmail(actor.getEmail());
        order.verify(roles).findByIdForUpdate(3L);
        order.verify(users).findByIdForUpdate(2L);
    }
    @Test void rechazaCambioPropioInclusoMismoRol() {
        when(roles.findByIdForUpdate(1L)).thenReturn(Optional.of(admin));
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(actor));
        assertThrows(DuplicateResourceException.class, () -> service.cambiarRol(1L, new UsuarioRoleUpdateRequestDTO(1L)));
        verify(users, never()).saveAndFlush(any());
    }
    @Test void protegeUltimoAdministradorActivo() {
        Usuario target = user(2, admin);
        when(roles.findByIdForUpdate(2L)).thenReturn(Optional.of(role(2, "LAWYER")));
        when(users.findByIdForUpdate(2L)).thenReturn(Optional.of(target));
        when(users.countByRolNameAndStatus("ADMIN", "ACTIVE")).thenReturn(1L);
        assertThrows(DuplicateResourceException.class, () -> service.cambiarRol(2L, new UsuarioRoleUpdateRequestDTO(2L)));
        assertSame(admin, target.getRol()); verify(users, never()).saveAndFlush(any());
    }
    @Test void permiteDegradarSiQuedaOtroAdministradorActivo() {
        when(roles.findByIdForUpdate(2L)).thenReturn(Optional.of(role(2, "LAWYER")));
        when(users.findByIdForUpdate(2L)).thenReturn(Optional.of(user(2, admin)));
        when(users.countByRolNameAndStatus("ADMIN", "ACTIVE")).thenReturn(2L);
        assertEquals("LAWYER", service.cambiarRol(2L, new UsuarioRoleUpdateRequestDTO(2L)).getRoleName());
    }
    @Test void rechazaActorDegradadoMientrasEsperabaBloqueo() {
        actor.setRol(role(2, "LAWYER"));
        assertThrows(AccessDeniedException.class, () -> service.cambiarRol(2L, new UsuarioRoleUpdateRequestDTO(1L)));
        verify(users, never()).findByIdForUpdate(any()); verifyNoInteractions(audit);
    }
    @Test void rechazaUsuarioORolInexistentes() {
        assertThrows(ResourceNotFoundException.class, () -> service.cambiarRol(99L, new UsuarioRoleUpdateRequestDTO(99L)));
        when(roles.findByIdForUpdate(2L)).thenReturn(Optional.of(role(2, "LAWYER")));
        assertThrows(ResourceNotFoundException.class, () -> service.cambiarRol(99L, new UsuarioRoleUpdateRequestDTO(2L)));
        verify(users, never()).saveAndFlush(any());
    }
    @Test void mismoRolNoModificaNiAudita() {
        when(roles.findByIdForUpdate(1L)).thenReturn(Optional.of(admin));
        when(users.findByIdForUpdate(2L)).thenReturn(Optional.of(user(2, admin)));
        service.cambiarRol(2L, new UsuarioRoleUpdateRequestDTO(1L));
        verify(users, never()).saveAndFlush(any()); verifyNoInteractions(audit);
    }
}
