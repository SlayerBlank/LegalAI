package pe.edu.upc.legalai.configs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.legalai.entities.Rol;
import pe.edu.upc.legalai.entities.Usuario;
import pe.edu.upc.legalai.repositories.IRolRepository;
import pe.edu.upc.legalai.repositories.IUsuarioRepository;

import java.util.Locale;

/**
 * Garantiza los roles fundamentales (ADMIN y USER) al iniciar la aplicación. En una base nueva no existía
 * ADMIN, por lo que nadie podía acceder a usuarios, roles ni auditoría.
 * Si se define LEGALAI_ADMIN_EMAIL, la cuenta ya registrada con ese correo recibe el rol ADMIN.
 * No crea cuentas ni maneja contraseñas: el usuario debe registrarse antes por /api/auth/register.
 */
@Component
public class RolesBootstrap implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(RolesBootstrap.class);

    private final IRolRepository roles;
    private final IUsuarioRepository usuarios;
    private final String adminEmail;

    public RolesBootstrap(IRolRepository roles, IUsuarioRepository usuarios,
                          @Value("${legalai.admin.email:${LEGALAI_ADMIN_EMAIL:}}") String adminEmail) {
        this.roles = roles;
        this.usuarios = usuarios;
        this.adminEmail = adminEmail == null ? "" : adminEmail.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        roles.crearRolUsuarioSiNoExiste();
        roles.crearRolAdminSiNoExiste();
        if (adminEmail.isEmpty()) {
            return;
        }
        Rol admin = roles.findByName("ADMIN")
                .orElseThrow(() -> new IllegalStateException("No se pudo garantizar el rol ADMIN"));
        usuarios.findByEmail(adminEmail).ifPresentOrElse(usuario -> asignarAdmin(usuario, admin),
                () -> LOGGER.warn("LEGALAI_ADMIN_EMAIL apunta a una cuenta que aún no está registrada"));
    }

    private void asignarAdmin(Usuario usuario, Rol admin) {
        if (usuario.getRol() != null && "ADMIN".equals(usuario.getRol().getName())) {
            return;
        }
        usuario.setRol(admin);
        usuarios.save(usuario);
        LOGGER.info("Rol ADMIN asignado a la cuenta configurada en LEGALAI_ADMIN_EMAIL (userId={})", usuario.getUserId());
    }
}
