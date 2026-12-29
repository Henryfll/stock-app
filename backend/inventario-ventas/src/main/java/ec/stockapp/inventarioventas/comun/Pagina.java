package ec.stockapp.inventarioventas.comun;

import java.util.List;

public record Pagina<T>(List<T> items, long total, int pagina, int tamano) {
}
