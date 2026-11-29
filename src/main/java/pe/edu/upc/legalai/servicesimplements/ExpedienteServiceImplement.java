package pe.edu.upc.legalai.servicesimplements;

import pe.edu.upc.legalai.exceptions.DuplicateResourceException;
import pe.edu.upc.legalai.repositories.IDocumentoRepository;
import pe.edu.upc.legalai.repositories.IDraftsRepository;
import pe.edu.upc.legalai.repositories.ISesionChatRepository;
import pe.edu.upc.legalai.repositories.ISummariesRepository;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.legalai.dtos.response.ExpedienteAbiertoConAbogadoResponseDTO;
import pe.edu.upc.legalai.dtos.response.ExpedienteCantidadSesionesResponseDTO;
import pe.edu.upc.legalai.dtos.response.UsuarioResponseDTO;
import pe.edu.upc.legalai.entities.Cliente;
import pe.edu.upc.legalai.entities.EstadoExpediente;
import pe.edu.upc.legalai.entities.Expediente;
import pe.edu.upc.legalai.entities.Usuario;
import pe.edu.upc.legalai.exceptions.ResourceNotFoundException;
import pe.edu.upc.legalai.exceptions.BadRequestException;
import pe.edu.upc.legalai.repositories.IClienteRepository;
import pe.edu.upc.legalai.repositories.IExpedienteRepository;
import pe.edu.upc.legalai.repositories.ExpedienteSpecifications;
import pe.edu.upc.legalai.dtos.request.ExpedienteRequestDTO;
import pe.edu.upc.legalai.dtos.response.ExpedienteResponseDTO;
import pe.edu.upc.legalai.servicesinterfaces.AuditLogService;
import pe.edu.upc.legalai.servicesinterfaces.IExpedienteService;
import pe.edu.upc.legalai.servicesinterfaces.IUsuarioService;

import java.time.LocalDate;
import java.util.List;

@Service
public class ExpedienteServiceImplement implements IExpedienteService {

    private final IExpedienteRepository expedienteRepository;
    private final IClienteRepository clienteRepository;
    private final IUsuarioService usuarioService;
    private final AuditLogService auditLogService;
    private final IDocumentoRepository documentoRepository;
    private final IDraftsRepository draftsRepository;
    private final ISesionChatRepository sesionChatRepository;
    private final ISummariesRepository summariesRepository;

    public ExpedienteServiceImplement(IExpedienteRepository expedienteRepository, IClienteRepository clienteRepository,
                                 IUsuarioService usuarioService, AuditLogService auditLogService,
                                 IDocumentoRepository documentoRepository, IDraftsRepository draftsRepository,
                                 ISesionChatRepository sesionChatRepository, ISummariesRepository summariesRepository) {
        this.expedienteRepository = expedienteRepository;
        this.clienteRepository = clienteRepository;
        this.usuarioService = usuarioService;
        this.auditLogService = auditLogService;
        this.documentoRepository = documentoRepository;
        this.draftsRepository = draftsRepository;
        this.sesionChatRepository = sesionChatRepository;
        this.summariesRepository = summariesRepository;
    }

    @Override
    @Transactional
    public ExpedienteResponseDTO registrar(ExpedienteRequestDTO request) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        Cliente cliente = getCliente(request.getClientId(), usuario.getUserId());
        Expediente expediente = new Expediente();
        expediente.setOwner(usuario);
        expediente.setClient(cliente);
        applyRequest(expediente, request);
        Expediente saved = expedienteRepository.save(expediente);
        auditLogService.registrar(usuario, "CREATE_CASE", "Expediente", saved.getCaseId(), saved.getTitle());
        if (saved.getStatus() == EstadoExpediente.CLOSED) {
            auditLogService.registrar(usuario, "CLOSE_CASE", "Expediente", saved.getCaseId(), saved.getTitle());
        }
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpedienteResponseDTO> listarPorUsuarioAutenticado() {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        return expedienteRepository.findByOwnerUserId(usuario.getUserId()).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpedienteResponseDTO> listarPorCliente(Long clientId) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        getCliente(clientId, usuario.getUserId());
        return expedienteRepository.findByClientClientIdAndOwnerUserId(clientId, usuario.getUserId()).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpedienteResponseDTO> listarPorEstadoYFecha(EstadoExpediente status, LocalDate openedFrom,
                                                              LocalDate openedTo) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        if (openedFrom != null && openedTo != null && openedFrom.isAfter(openedTo)) {
            throw new BadRequestException("La fecha openedFrom no puede ser posterior a openedTo");
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "openedAt").and(Sort.by(Sort.Direction.DESC, "caseId"));
        return expedienteRepository
                .findAll(ExpedienteSpecifications.conFiltros(usuario.getUserId(), status, openedFrom, openedTo), sort)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpedienteResponseDTO> filtrarPorClienteEstadoYFechaApertura(
            Long clientId, EstadoExpediente status, LocalDate openedFrom, LocalDate openedTo) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        if (openedFrom.isAfter(openedTo)) {
            throw new BadRequestException("openedFrom no puede ser posterior a openedTo");
        }
        getCliente(clientId, usuario.getUserId());
        return expedienteRepository.findByClientClientIdAndOwnerUserIdAndStatusAndOpenedAtBetween(
                        clientId, usuario.getUserId(), status, openedFrom, openedTo).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ExpedienteResponseDTO buscarPorId(Long id) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        return toResponse(getExpediente(id, usuario.getUserId()));
    }

    @Override
    @Transactional
    public ExpedienteResponseDTO actualizar(Long id, ExpedienteRequestDTO request) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        Expediente expediente = getExpediente(id, usuario.getUserId());
        Cliente cliente = getCliente(request.getClientId(), usuario.getUserId());
        EstadoExpediente previousStatus = expediente.getStatus();
        expediente.setClient(cliente);
        applyRequest(expediente, request);
        Expediente saved = expedienteRepository.saveAndFlush(expediente);
        auditLogService.registrar(usuario, "UPDATE_CASE", "Expediente", saved.getCaseId(), saved.getTitle());
        if (previousStatus != EstadoExpediente.CLOSED && saved.getStatus() == EstadoExpediente.CLOSED) {
            auditLogService.registrar(usuario, "CLOSE_CASE", "Expediente", saved.getCaseId(), saved.getTitle());
        }
        return toResponse(saved);
    }

    @Override
    @Transactional
    public void eliminar(Long id) {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        Expediente expediente = getExpediente(id, usuario.getUserId());
        validarSinDependencias(expediente.getCaseId());
        auditLogService.registrar(usuario, "DELETE_CASE", "Expediente", expediente.getCaseId(), expediente.getTitle());
        expedienteRepository.delete(expediente);
    }

    // HU-021: un expediente con informacion asociada no se elimina, para preservar la integridad.
    private void validarSinDependencias(Long caseId) {
        long documentos = documentoRepository.countByExpedienteCaseId(caseId);
        long borradores = draftsRepository.countByExpedienteCaseId(caseId);
        long sesiones = sesionChatRepository.countByExpediente_CaseId(caseId);
        long resumenes = summariesRepository.countByExpedienteCaseId(caseId);
        if (documentos + borradores + sesiones + resumenes > 0) {
            throw new DuplicateResourceException("No se puede eliminar el expediente porque tiene informacion asociada: "
                    + documentos + " documento(s), " + borradores + " borrador(es), "
                    + sesiones + " sesion(es) de chat y " + resumenes + " resumen(es). Eliminelos primero.");
        }
    }

    private Cliente getCliente(Long clientId, Long userId) {
        return clienteRepository.findByClientIdAndOwnerUserId(clientId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente no encontrado"));
    }

    private Expediente getExpediente(Long caseId, Long userId) {
        return expedienteRepository.findByCaseIdAndOwnerUserId(caseId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Expediente no encontrado"));
    }

    private void applyRequest(Expediente expediente, ExpedienteRequestDTO request) {
        EstadoExpediente status = request.getStatus() == null ? expediente.getStatus() : request.getStatus();
        LocalDate openedAt = request.getOpenedAt() == null ? expediente.getOpenedAt() : request.getOpenedAt();
        if (openedAt == null) {
            openedAt = LocalDate.now();
        }
        LocalDate closedAt = request.getClosedAt();
        if (status == EstadoExpediente.OPEN || status == EstadoExpediente.IN_PROGRESS) {
            if (closedAt != null) {
                throw new BadRequestException("Un expediente abierto no puede tener fecha de cierre");
            }
        } else if (closedAt == null) {
            closedAt = expediente.getClosedAt();
            if (closedAt == null && status == EstadoExpediente.CLOSED) {
                closedAt = LocalDate.now();
            }
        }
        if (closedAt != null && closedAt.isBefore(openedAt)) {
            throw new BadRequestException("La fecha de cierre no puede ser anterior a la fecha de apertura");
        }
        expediente.setTitle(request.getTitle());
        expediente.setDescription(request.getDescription());
        expediente.setStatus(status);
        expediente.setOpenedAt(openedAt);
        expediente.setClosedAt(closedAt);
    }

    private ExpedienteResponseDTO toResponse(Expediente expediente) {
        return new ExpedienteResponseDTO(
                expediente.getCaseId(),
                expediente.getClient().getClientId(),
                expediente.getTitle(),
                expediente.getDescription(),
                expediente.getStatus(),
                expediente.getOpenedAt(),
                expediente.getClosedAt(),
                expediente.getCreatedAt(),
                expediente.getUpdatedAt()
        );
    }
    @Override
    @Transactional(readOnly = true)
    public List<ExpedienteAbiertoConAbogadoResponseDTO> listarCasosAbiertosConAbogado() {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        return expedienteRepository.findByOwnerUserIdAndStatusOrderByUpdatedAtDesc(usuario.getUserId(), EstadoExpediente.OPEN)
                .stream()
                .map(this::toOpenWithLawyerResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpedienteCantidadSesionesResponseDTO> listarCantidadSesionesPorExpediente() {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        return expedienteRepository.contarSesionesPorExpediente(usuario.getUserId());
    }

    private ExpedienteAbiertoConAbogadoResponseDTO toOpenWithLawyerResponse(Expediente expediente) {
        Usuario abogado = expediente.getOwner();
        UsuarioResponseDTO abogadoResponse = new UsuarioResponseDTO(
                abogado.getUserId(),
                abogado.getRol().getRoleId(),
                abogado.getRol().getName(),
                abogado.getFullName(),
                abogado.getEmail(),
                abogado.getStatus(),
                abogado.getCreatedAt(),
                abogado.getUpdatedAt());
        return new ExpedienteAbiertoConAbogadoResponseDTO(
                expediente.getCaseId(),
                expediente.getTitle(),
                expediente.getDescription(),
                expediente.getStatus(),
                expediente.getOpenedAt(),
                expediente.getUpdatedAt(),
                abogadoResponse);
    }
}
