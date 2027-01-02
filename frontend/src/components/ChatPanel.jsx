import { useEffect, useRef } from 'react';

export default function ChatPanel({ messages, records, message, setMessage, disabled, waitingForReply, onSend, onSelect, onChooseProcess, processOptions = [], canUpdate = false, canEditRecord = () => canUpdate, conversationInvalid = false }) {
  const conversation = useRef(null);
  useEffect(() => {
    const node = conversation.current;
    if (!node) return;
    node.scrollTop = node.scrollHeight;
  }, [messages, waitingForReply]);
  return <section className="panel">
    <div id="messages" ref={conversation} role="log" aria-label="Sohbet">
      {messages.map((item, index) => <p key={index} className={item.kind}>{item.text}</p>)}
      {waitingForReply && <div className="assistant typing-indicator" role="status" aria-label="Asistan yanıt hazırlıyor">
        <span aria-hidden="true" /><span aria-hidden="true" /><span aria-hidden="true" />
      </div>}
    </div>
    {processOptions.length > 0 && !messages.some(item => item.kind === 'human') && <div className="process-options" role="group" aria-label="İşlem seçimi">
      {processOptions.map(label =>
        <button key={label} type="button" className="secondary" disabled={disabled || conversationInvalid} onClick={() => onChooseProcess(label)}>{label}</button>)}
    </div>}
    <form onSubmit={onSend}>
      <label htmlFor="message">Agent’a mesajınız</label>
      <textarea id="message" maxLength={4000} rows={3} required placeholder="Yapmak istediğiniz işlemi yazın…" value={message} onChange={e => setMessage(e.target.value)} disabled={disabled || conversationInvalid} />
      <button type="submit" disabled={disabled || conversationInvalid || !message.trim()}>Gönder</button>
    </form>
    <details className="help-details"><summary>Veriler nasıl kullanılıyor?</summary><p className="hint">Sohbet metni model sağlayıcısına gönderilir. Kaydı seçtikten sonra yeni response’u düzenleme adımında girin; bu içerik modele gönderilmez.</p></details>
    <div id="records">{records.map(record => <button key={record.id} disabled={disabled} onClick={() => onSelect(record.id)}>{record.clientCode} · {record.serviceCode} · Kayıt #{record.id} — {canEditRecord(record) ? 'düzenlemek' : 'görüntülemek'} için seç <span className="record-arrow" aria-hidden="true">→</span></button>)}</div>
  </section>;
}
