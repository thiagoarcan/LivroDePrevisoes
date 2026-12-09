# Testes no Samsung Galaxy Tab S4 (SM-T835)

Em 09/12/2026 o APK Livro de turno 1.3.1, código 5, foi instalado sobre o pacote br.com.livrodeprevisoes.tabela e abriu no Android 10. O arquivo livro-data.json preexistente manteve o tamanho de 175.815 bytes e a data de modificação. As escritas de teste usaram um pacote isolado. Os dois pacotes temporários de verificação foram removidos.

| Verificação | Evidência |
|---|---|
| Livro e Jornada | 128 testes instrumentados passaram na compilação de verificação 1.3.1. Cobertura inclui cadastros, previsões, alarmes, histórico, persistência, backups, frequência, visitas, férias, apuração e C04. |
| Alarme de previsão | O Android entregou a notificação programada. A auditoria da previsão registrou o acionamento da vibração e o reconhecimento cancelou a notificação. |
| Vibração | Um teste adicional percorreu as cinco prioridades nos modos sonoro e vibratório. O serviço do motor registrou amplitude 255 e magnitude 10000 com a intensidade Samsung temporariamente em 5. Intervalo de 180 ms entre pulsos, sem repetição infinita. |
| Preferências após o teste | Modo sonoro 2 e intensidade de notificações Samsung 0, conforme a preferência do usuário. Com intensidade 0, o próprio serviço da Samsung registrou magnitude 0. |
| Jornada com tela apagada | A notificação agendada foi entregue. Após o acerto da data, a entrega das 06h44 foi observada também fora do processo de testes e o usuário confirmou que ouviu. |
| Data e hora | Tablet alinhado ao computador por autorização do usuário. Verificação por segundos desde a época Unix retornou o mesmo valor nos dois equipamentos, com horário automático ligado. |
| Navegação | No aplicativo instalado foram abertos os 11 destinos do Livro e os 12 da Jornada, incluindo o resumo mensal pela busca C04, os formulários de jornada e as configurações de localização e alarmes. |
| Localização simulada | Em execução no tablet, posições sintéticas acionaram o processamento de entradas e saídas e o registro de uma visita, inclusive com a tela apagada. |
| Localização real | Pendente. No teste junto à janela, com permissões precisas e provedores de localização ativos, o Android não entregou posição real com precisão de até 40 m em 120 s. A permissão temporária foi retirada. Falta repetir em local aberto. |

| Prioridade | Pulsos | Duração de cada pulso |
|---|---:|---:|
| Baixa | 1 | 350 ms |
| Normal | 2 | 500 ms |
| Alta | 3 | 650 ms |
| Crítica | 4 | 800 ms |
| Urgente | 5 | 950 ms |

SHA-256 do APK de entrega: 49C10FAB4878F5786BA89D84448A64AE1ADC38EA6A5FC4C964C9C35259C4BB8A.
