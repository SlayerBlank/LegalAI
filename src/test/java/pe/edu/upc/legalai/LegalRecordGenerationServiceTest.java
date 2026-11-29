package pe.edu.upc.legalai;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pe.edu.upc.legalai.dtos.request.DraftsRequestDTO;
import pe.edu.upc.legalai.dtos.request.SummariesRequestDTO;
import pe.edu.upc.legalai.dtos.response.IAResponseDTO;
import pe.edu.upc.legalai.entities.Documento;
import pe.edu.upc.legalai.entities.Expediente;
import pe.edu.upc.legalai.entities.Usuario;
import pe.edu.upc.legalai.exceptions.BadRequestException;
import pe.edu.upc.legalai.exceptions.ResourceNotFoundException;
import pe.edu.upc.legalai.repositories.IDocumentoRepository;
import pe.edu.upc.legalai.repositories.IExpedienteRepository;
import pe.edu.upc.legalai.servicesimplements.LegalRecordGenerationService;
import pe.edu.upc.legalai.servicesinterfaces.IAService;
import pe.edu.upc.legalai.servicesinterfaces.IUsuarioService;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class LegalRecordGenerationServiceTest {
    private final IExpedienteRepository cases = mock(IExpedienteRepository.class);
    private final IDocumentoRepository documents = mock(IDocumentoRepository.class);
    private final IUsuarioService users = mock(IUsuarioService.class);
    private final IAService ai = mock(IAService.class);
    private final LegalRecordGenerationService service =
            new LegalRecordGenerationService(cases, documents, users, ai, new ObjectMapper());

    @BeforeEach
    void authenticate() {
        Usuario user = new Usuario();
        user.setUserId(7L);
        when(users.obtenerUsuarioAutenticado()).thenReturn(user);
    }

    @Test
    void generateDraftFromOwnedCaseAndInstructions() {
        Expediente expediente = new Expediente();
        expediente.setTitle("Expediente de prueba");
        when(cases.findByCaseIdAndOwnerUserId(4L, 7L)).thenReturn(Optional.of(expediente));
        var output = new IAResponseDTO();
        output.setAnswer("Propuesta de escrito");
        when(ai.generarRespuestaDocumental(argThat(request ->
                request.context().contains("Expediente de prueba")
                        && request.question().contains("Solicitud")
                        && request.question().contains("Incluye antecedentes")))).thenReturn(output);
        var request = new DraftsRequestDTO();
        request.setCaseId(4L);
        request.setTitle("Demanda");
        request.setDraftType("Solicitud");
        request.setPrompt("Incluye antecedentes");

        service.complete(request);

        assertEquals("Propuesta de escrito", request.getContent());
    }

    @Test
    void preserveManualText() {
        var request = new SummariesRequestDTO();
        request.setContent("Resumen manual");

        service.complete(request);

        assertEquals("Resumen manual", request.getContent());
        verifyNoInteractions(ai, documents, cases);
    }

    @Test
    void rejectForeignOrUnprocessedDocumentBeforeCallingProvider() {
        var request = new SummariesRequestDTO();
        request.setDocumentId(9L);
        request.setSummaryType("Ejecutivo");
        assertThrows(ResourceNotFoundException.class, () -> service.complete(request));

        when(documents.findByDocumentIdAndExpedienteOwnerUserId(9L, 7L))
                .thenReturn(Optional.of(new Documento()));
        assertThrows(BadRequestException.class, () -> service.complete(request));
        verifyNoInteractions(ai);
    }

    @Test
    void summarizeOnlyTheSelectedDocument() {
        var request = new SummariesRequestDTO();
        request.setDocumentId(9L);
        request.setSummaryType("Ejecutivo");
        var document = new Documento();
        document.setDocumentId(9L);
        document.setFileName("contrato.pdf");
        document.setExtractedText("Texto del contrato");
        when(documents.findByDocumentIdAndExpedienteOwnerUserId(9L, 7L)).thenReturn(Optional.of(document));
        var output = new IAResponseDTO();
        output.setAnswer("Resumen del documento");
        when(ai.generarRespuestaDocumental(argThat(input ->
                input.context().contains("contrato.pdf") && input.context().contains("Texto del contrato")
                        && input.question().contains("Ejecutivo")))).thenReturn(output);

        service.complete(request);

        assertEquals("Resumen del documento", request.getContent());
        verifyNoInteractions(cases);
    }
}
