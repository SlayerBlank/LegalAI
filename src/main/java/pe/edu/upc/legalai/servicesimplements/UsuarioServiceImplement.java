package pe.edu.upc.legalai.servicesimplements;

import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import pe.edu.upc.legalai.entities.Usuario;
import pe.edu.upc.legalai.exceptions.UnauthorizedException;
import pe.edu.upc.legalai.repositories.IUsuarioRepository;
import pe.edu.upc.legalai.dtos.response.UsuarioResponseDTO;
import pe.edu.upc.legalai.servicesinterfaces.IUsuarioService;
import pe.edu.upc.legalai.dtos.request.UsuarioUpdateRequestDTO;
import pe.edu.upc.legalai.exceptions.BadRequestException;
import pe.edu.upc.legalai.exceptions.DuplicateResourceException;
import pe.edu.upc.legalai.exceptions.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.data.domain.Sort;
import java.util.List;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.access.AccessDeniedException;
import pe.edu.upc.legalai.entities.Rol;
import pe.edu.upc.legalai.repositories.IRolRepository;
import pe.edu.upc.legalai.servicesinterfaces.AuditLogService;
import pe.edu.upc.legalai.dtos.request.UsuarioCreateRequestDTO;
import pe.edu.upc.legalai.dtos.request.UsuarioRoleUpdateRequestDTO;

@Service
public class UsuarioServiceImplement implements IUsuarioService {

    private final IUsuarioRepository usuarioRepository;
    private final IRolRepository rolRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;

    public UsuarioServiceImplement(IUsuarioRepository usuarioRepository, IRolRepository rolRepository,
                                   PasswordEncoder passwordEncoder, AuditLogService auditLogService) {
        this.usuarioRepository = usuarioRepository;
        this.rolRepository = rolRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UsuarioResponseDTO registrar(UsuarioCreateRequestDTO request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadRequestException("La contrasena no debe superar los 72 bytes UTF-8");
        }
        Usuario actor = bloquearAdministracion();
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (usuarioRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("El correo ya esta registrado");
        }
        Rol rol = getRolForUpdate(request.roleId());
        Usuario usuario = new Usuario();
        usuario.setFullName(request.fullName().trim());
        usuario.setEmail(email);
        usuario.setPasswordHash(passwordEncoder.encode(request.password()));
        usuario.setRol(rol);
        usuario.setStatus("ACTIVE");
        Usuario saved = usuarioRepository.saveAndFlush(usuario);
        auditLogService.registrar(actor, "CREATE_USER", "Usuario", saved.getUserId(),
                "Usuario creado con roleId=" + rol.getRoleId());
        return toResponse(saved);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UsuarioResponseDTO cambiarRol(Long id, UsuarioRoleUpdateRequestDTO request) {
        // Always acquire the same stable row first, before reading/counting administrators.
        // This serializes concurrent demotions (including administrators demoting each other).
        Usuario actor = bloquearAdministracion();
        Rol rol = getRolForUpdate(request.roleId());
        Usuario usuario = getUsuario(id, true);
        if (usuario.getUserId().equals(actor.getUserId())) {
            throw new DuplicateResourceException("No se permite cambiar el rol de la cuenta autenticada");
        }
        if (usuario.getRol().getRoleId().equals(rol.getRoleId())) {
            return toResponse(usuario);
        }
        if ("ADMIN".equals(usuario.getRol().getName()) && "ACTIVE".equals(usuario.getStatus())
                && !"ADMIN".equals(rol.getName())
                && usuarioRepository.countByRolNameAndStatus("ADMIN", "ACTIVE") <= 1) {
            throw new DuplicateResourceException("Debe permanecer al menos un administrador activo");
        }
        Long previousRoleId = usuario.getRol().getRoleId();
        usuario.setRol(rol);
        Usuario saved = usuarioRepository.saveAndFlush(usuario);
        auditLogService.registrar(actor, "CHANGE_USER_ROLE", "Usuario", id,
                "roleId anterior=" + previousRoleId + "; roleId nuevo=" + rol.getRoleId());
        return toResponse(saved);
    }

    private Usuario bloquearAdministracion() {
        rolRepository.findByNameForUpdate("ADMIN")
                .orElseThrow(() -> new ResourceNotFoundException("Rol ADMIN no encontrado"));
        // The JWT filter may have authorized before waiting for the lock. Recheck persisted role.
        Usuario actor = obtenerUsuarioAutenticado();
        if (!"ADMIN".equals(actor.getRol().getName())) {
            throw new AccessDeniedException("La administracion de usuarios requiere ROLE_ADMIN");
        }
        return actor;
    }

    private Rol getRolForUpdate(Long id) {
        if (id == null || id <= 0) throw new BadRequestException("El ID del rol debe ser positivo");
        return rolRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rol no encontrado"));
    }

    @Override
    @Transactional(readOnly = true)
    public Usuario obtenerUsuarioAutenticado() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new UnauthorizedException("Usuario no autenticado");
        }
        return usuarioRepository.findByEmail(authentication.getName())
                .filter(usuario -> "ACTIVE".equals(usuario.getStatus()))
                .orElseThrow(() -> new UnauthorizedException("Usuario autenticado no encontrado"));
    }

    @Override
    @Transactional(readOnly = true)
    public UsuarioResponseDTO obtenerPerfilAutenticado() {
        return toResponse(obtenerUsuarioAutenticado());
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public List<UsuarioResponseDTO> listar() {
        return usuarioRepository.findAll(Sort.by("userId")).stream().map(this::toResponse).toList();
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public UsuarioResponseDTO buscarPorId(Long id) {
        return toResponse(getUsuario(id));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public UsuarioResponseDTO actualizar(Long id, UsuarioUpdateRequestDTO request) {
        Usuario usuario = getUsuario(id, true);
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (usuarioRepository.existsByEmailIgnoreCaseAndUserIdNot(email, id)) {
            throw new DuplicateResourceException("El correo ya esta registrado");
        }
        // JWT sub is the email. Reassigning it could authenticate an old token as another account.
        if (!usuario.getEmail().equals(email)) {
            throw new BadRequestException("El correo es la identidad JWT y no puede modificarse");
        }
        usuario.setFullName(request.fullName().trim());
        return toResponse(usuarioRepository.saveAndFlush(usuario));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public void eliminar(Long id) {
        Usuario usuario = getUsuario(id, true);
        if ("ADMIN".equalsIgnoreCase(usuario.getRol().getName())
                || usuario.getUserId().equals(obtenerUsuarioAutenticado().getUserId())) {
            throw new DuplicateResourceException("No se permite dar de baja administradores ni la cuenta autenticada");
        }
        // Preserve FK history and reserve the email against reuse by an outstanding JWT.
        usuario.setStatus("INACTIVE");
        usuarioRepository.saveAndFlush(usuario);
    }

    private Usuario getUsuario(Long id) {
        return getUsuario(id, false);
    }

    private Usuario getUsuario(Long id, boolean forUpdate) {
        if (id == null || id <= 0) {
            throw new BadRequestException("El ID del usuario debe ser positivo");
        }
        return (forUpdate ? usuarioRepository.findByIdForUpdate(id) : usuarioRepository.findById(id))
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    public UsuarioResponseDTO toResponse(Usuario usuario) {
        return new UsuarioResponseDTO(
                usuario.getUserId(),
                usuario.getRol().getRoleId(),
                usuario.getRol().getName(),
                usuario.getFullName(),
                usuario.getEmail(),
                usuario.getStatus(),
                usuario.getCreatedAt(),
                usuario.getUpdatedAt()
        );
    }
}
