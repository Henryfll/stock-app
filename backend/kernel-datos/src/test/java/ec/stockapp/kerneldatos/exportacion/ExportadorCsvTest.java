package ec.stockapp.kerneldatos.exportacion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExportadorCsvTest {

    @Test
    void entrecomillaLoQueLoNecesitaYDuplicaLasComillas() {
        assertThat(ExportadorCsv.celda("a,b", true)).isEqualTo("\"a,b\"");
        assertThat(ExportadorCsv.celda("dijo \"hola\"", true)).isEqualTo("\"dijo \"\"hola\"\"\"");
        assertThat(ExportadorCsv.celda("línea\nnueva", true)).isEqualTo("\"línea\nnueva\"");
        assertThat(ExportadorCsv.celda("simple", true)).isEqualTo("simple");
    }

    @Test
    void neutralizaLasFormulasSoloEnTextos() {
        assertThat(ExportadorCsv.celda("=SUMA(A1)", true)).isEqualTo("'=SUMA(A1)");
        assertThat(ExportadorCsv.celda("@cmd", true)).isEqualTo("'@cmd");
        assertThat(ExportadorCsv.celda("-5.00", false)).as("un número negativo no es texto").isEqualTo("-5.00");
    }
}
