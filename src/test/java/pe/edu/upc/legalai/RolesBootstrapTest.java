package pe.edu.upc.legalai;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pe.edu.upc.legalai.configs.RolesBootstrap;
import pe.edu.upc.legalai.entities.Rol;
import pe.edu.upc.legalai.entities.Usuario;
import pe.edu.upc.legalai.repositories.IRolRepository;
import pe.edu.upc.legalai.repositories.IUsuarioRepository;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RolesBootstrapTest {

    private IRolRepository roles;
    private IUsuarioRepository usuarios;
    private Rol admin;
    private Rol user;

    @BeforeEach
    void setup() {
        roles = mock(IRolRepository.class);
        usuarios = mock(IUsuarioRepository.class);
        admin = new Rol();
        admin.setName("ADMIN");
        user = new Rol();
        user.setName("USER");
        when(roles.findByName("ADMIN")).thenReturn(Optional.of(admin));
    }

    @Test
    void sinCorreoConfiguradoSoloGarantizaLosRoles() {
        new RolesBootstrap(roles, usuarios, "").run(null);

        verify(roles).crearRolUsuarioSiNoExiste();
        verify(roles).crearRolAdminSiNoExiste();
        verify(usuarios, never()).findByEmail(anyString());
        verify(usuarios, never()).save(any());
    }

    @Test
    void asignaAdminALaCuentaConfiguradaNormalizandoElCorreo() {
        Usuario cuenta = new Usuario();
        cuenta.setEmail("lider@legalai.pe");
        cuenta.setRol(user);
        when(usuarios.findByEmail("lider@legalai.pe")).thenReturn(Optional.of(cuenta));

        new RolesBootstrap(roles, usuarios, "  Lider@LegalAI.pe ").run(null);

        assertSame(admin, cuenta.getRol());
        verify(usuarios).save(cuenta);
    }

    @Test
    void noGuardaSiLaCuentaYaEsAdmin() {
        Usuario cuenta = new Usuario();
        cuenta.setRol(admin);
        when(usuarios.findByEmail("lider@legalai.pe")).thenReturn(Optional.of(cuenta));

        new RolesBootstrap(roles, usuarios, "lider@legalai.pe").run(null);

        verify(usuarios, never()).save(any());
    }

    @Test
    void cuentaNoRegistradaNoFallaNiCreaUsuarios() {
        when(usuarios.findByEmail("nadie@legalai.pe")).thenReturn(Optional.empty());

        new RolesBootstrap(roles, usuarios, "nadie@legalai.pe").run(null);

        verify(usuarios, never()).save(any());
    }
}
