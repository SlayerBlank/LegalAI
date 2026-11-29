package pe.edu.upc.legalai;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.edu.upc.legalai.controllers.ChatController;
import pe.edu.upc.legalai.controllers.ExpedienteController;
import pe.edu.upc.legalai.dtos.response.ChatSessionResponseDTO;
import pe.edu.upc.legalai.dtos.response.ExpedienteAbiertoConAbogadoResponseDTO;
import pe.edu.upc.legalai.dtos.response.UsuarioResponseDTO;
import pe.edu.upc.legalai.entities.EstadoExpediente;
import pe.edu.upc.legalai.exceptions.BadRequestException;
import pe.edu.upc.legalai.exceptions.GlobalExceptionHandler;
import pe.edu.upc.legalai.exceptions.ResourceNotFoundException;
import pe.edu.upc.legalai.servicesinterfaces.ChatService;
import pe.edu.upc.legalai.servicesinterfaces.DocumentoPreparationService;
import pe.edu.upc.legalai.servicesinterfaces.IDocumentoService;
import pe.edu.upc.legalai.servicesinterfaces.IExpedienteService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConsultasHU63HU69ControllerTest {

    private IExpedienteService expedienteService;
    private ChatService chatService;
    private MockMvc casesMvc;
    private MockMvc chatMvc;

    @BeforeEach
    void setup() {
        expedienteService = mock(IExpedienteService.class);
        chatService = mock(ChatService.class);
        casesMvc = MockMvcBuilders.standaloneSetup(new ExpedienteController(expedienteService,
                        mock(IDocumentoService.class), mock(DocumentoPreparationService.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        chatMvc = MockMvcBuilders.standaloneSetup(new ChatController(chatService))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void casosAbiertosIncluyenLosDatosDelAbogadoHU63() throws Exception {
        UsuarioResponseDTO abogado = new UsuarioResponseDTO(6L, 2L, "USER", "Ana Torres", "ana@legalai.test",
                "ACTIVE", LocalDateTime.now(), LocalDateTime.now());
        when(expedienteService.listarCasosAbiertosConAbogado()).thenReturn(List.of(
                new ExpedienteAbiertoConAbogadoResponseDTO(3L, "Demanda laboral", "Despido arbitrario",
                        EstadoExpediente.OPEN, LocalDate.now(), LocalDateTime.now(), abogado)));

        casesMvc.perform(get("/api/cases/open-with-lawyer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].abogado.fullName").value("Ana Torres"));
    }

    @Test
    void sinCasosAbiertosDevuelveListaVaciaHU63() throws Exception {
        when(expedienteService.listarCasosAbiertosConAbogado()).thenReturn(List.of());

        casesMvc.perform(get("/api/cases/open-with-lawyer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void sesionesPorExpedienteYRangoDeActividadHU69() throws Exception {
        LocalDateTime from = LocalDateTime.of(2026, 11, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 30, 23, 59, 59);
        when(chatService.filtrarPorExpedienteYRangoActividad(eq(7L), eq(from), eq(to))).thenReturn(List.of(
                new ChatSessionResponseDTO(12L, 7L, null, "Consulta de plazos", 4L, from, to)));

        chatMvc.perform(get("/api/chat/sessions/filter-by-case-and-date")
                        .param("caseId", "7")
                        .param("from", "2026-11-01T00:00:00")
                        .param("to", "2026-11-30T23:59:59"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sessionId").value(12))
                .andExpect(jsonPath("$[0].caseId").value(7));
    }

    @Test
    void rangoInvertidoSeRechazaHU69() throws Exception {
        LocalDateTime from = LocalDateTime.of(2026, 11, 30, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 1, 0, 0);
        when(chatService.filtrarPorExpedienteYRangoActividad(eq(7L), eq(from), eq(to)))
                .thenThrow(new BadRequestException("from no puede ser posterior a to"));

        chatMvc.perform(get("/api/chat/sessions/filter-by-case-and-date")
                        .param("caseId", "7")
                        .param("from", "2026-11-30T00:00:00")
                        .param("to", "2026-11-01T00:00:00"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expedienteAjenoDevuelve404HU69() throws Exception {
        LocalDateTime from = LocalDateTime.of(2026, 11, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 30, 0, 0);
        when(chatService.filtrarPorExpedienteYRangoActividad(eq(99L), eq(from), eq(to)))
                .thenThrow(new ResourceNotFoundException("Expediente no encontrado"));

        chatMvc.perform(get("/api/chat/sessions/filter-by-case-and-date")
                        .param("caseId", "99")
                        .param("from", "2026-11-01T00:00:00")
                        .param("to", "2026-11-30T00:00:00"))
                .andExpect(status().isNotFound());
    }

    @Test
    void faltanParametrosObligatoriosHU69() throws Exception {
        chatMvc.perform(get("/api/chat/sessions/filter-by-case-and-date").param("caseId", "7"))
                .andExpect(status().isBadRequest());
    }
}
