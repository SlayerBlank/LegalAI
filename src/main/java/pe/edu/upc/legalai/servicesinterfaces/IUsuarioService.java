package pe.edu.upc.legalai.servicesinterfaces;

import pe.edu.upc.legalai.entities.Usuario;
import pe.edu.upc.legalai.dtos.response.UsuarioResponseDTO;
import pe.edu.upc.legalai.dtos.request.UsuarioUpdateRequestDTO;
import pe.edu.upc.legalai.dtos.request.UsuarioCreateRequestDTO;
import pe.edu.upc.legalai.dtos.request.UsuarioRoleUpdateRequestDTO;
import java.util.List;

public interface IUsuarioService {

    UsuarioResponseDTO registrar(UsuarioCreateRequestDTO request);

    UsuarioResponseDTO cambiarRol(Long id, UsuarioRoleUpdateRequestDTO request);

    Usuario obtenerUsuarioAutenticado();

    UsuarioResponseDTO obtenerPerfilAutenticado();

    List<UsuarioResponseDTO> listar();

    UsuarioResponseDTO buscarPorId(Long id);

    UsuarioResponseDTO actualizar(Long id, UsuarioUpdateRequestDTO request);

    void eliminar(Long id);
}
