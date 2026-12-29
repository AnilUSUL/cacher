import { verifySubmission } from '../operationTypes.js';
import { useEffect, useRef, useState } from 'react';

export default function useSingleDelete({ api, endpoint, data, enabled, blocked, busy, setBusy, setUncertain, setNotice, refresh, label }) {
  const [selected, setSelected] = useState(null);
  const running = useRef(false), mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  useEffect(() => { setSelected(null); }, [data, enabled]);
  const disabled = blocked || busy || !enabled;
  async function remove() {
    if (disabled || !selected || running.current) return;
    running.current = true; setBusy(true); setNotice(null);
    try {
      const submission = verifySubmission(await api(`${endpoint}/${selected.id}?version=${selected.version}`, 'DELETE')); 
      if (!mounted.current) return;
      setSelected(null);
      setNotice({ type: 'success', message: `${label(selected)} (#${selected.id}) için silme talebi onaya gönderildi. Talep No: ${submission.requestId}. Kayıt henüz silinmedi.` });
      refresh();
    } catch (error) {
      if (!mounted.current) return;
      setSelected(null); setUncertain(!!error.uncertain);
      setNotice({ type: 'error', message: error.message + (error.uncertain ? ' İşlem sonucu belirsiz. Yeni bir talep göndermeden önce Onaylar ekranını kontrol edip listeyi yenileyin.' : '') });
    } finally {
      running.current = false;
      if (mounted.current) setBusy(false);
    }
  }
  return { selected, confirming: !!selected, disabled, busy, remove,
    selectedLabel: selected ? `${label(selected)} (#${selected.id})` : '',
    open: row => { if (!disabled && !selected) setSelected(row); },
    cancel: () => { if (!busy && !running.current) setSelected(null); } };
}
