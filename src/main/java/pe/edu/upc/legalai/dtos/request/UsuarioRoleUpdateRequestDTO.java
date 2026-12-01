package pe.edu.upc.legalai.dtos.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "Cambio administrativo del rol de otro usuario. No modifica perfil ni estado.")
public record UsuarioRoleUpdateRequestDTO(@NotNull @Positive Long roleId) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Solo se permite roleId");
    }
}
