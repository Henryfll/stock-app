package ec.stockapp.kerneldatos.outbox;

import ec.stockapp.contratos.eventos.SobreEvento;

/** Puerto hacia el bus de mensajes (RabbitMQ en producción). Debe lanzar excepción si no pudo entregar. */
@FunctionalInterface
public interface PublicadorDeEventos {

    void publicar(SobreEvento evento);
}
