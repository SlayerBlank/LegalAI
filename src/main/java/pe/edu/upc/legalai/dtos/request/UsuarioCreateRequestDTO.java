package pe.edu.upc.legalai.dtos.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

@Schema(description = "Creacion administrativa. Asigna un rol existente sin emitir JWT.")
public record UsuarioCreateRequestDTO(
        @NotBlank @Size(max = 150) String fullName,
        @NotBlank @Email @Size(max = 150) String email,
        @NotBlank @Size(min = 8, max = 100)
        @Schema(description = "Minimo 8 caracteres y maximo 72 bytes UTF-8", format = "password",
                accessMode = Schema.AccessMode.WRITE_ONLY) String password,
        @NotNull @Positive Long roleId) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Solo se permiten fullName, email, password y roleId");
    }
}
