import { useEffect, useRef, useState } from 'react';
import { generatePath, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { roomError, startProductionConsultation } from './supportApi';

export function ConsultationStartButton({ search }: { search: string }) {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string>();
  const container = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const active = useRef(true);
  const inFlight = useRef(false);

  useEffect(() => {
    active.current = true;
    return () => {
      active.current = false;
    };
  }, []);

  useEffect(() => {
    if (!open || pending) return;
    function closeOutside(event: PointerEvent) {
      if (
        event.target instanceof Node &&
        !container.current?.contains(event.target)
      ) {
        setOpen(false);
      }
    }
    document.addEventListener('pointerdown', closeOutside);
    return () => document.removeEventListener('pointerdown', closeOutside);
  }, [open, pending]);

  async function start() {
    if (inFlight.current) return;
    inFlight.current = true;
    setPending(true);
    setError(undefined);
    try {
      const roomId = await startProductionConsultation();
      if (!active.current) return;
      const returnParams = new URLSearchParams(search);
      returnParams.delete('cursor');
      navigate(generatePath(paths.C04, { roomId }), {
        state: {
          returnTo: { pathname: paths.C03, search: returnParams.toString() },
        },
      });
    } catch (cause) {
      if (active.current) setError(roomError(cause));
    } finally {
      inFlight.current = false;
      if (active.current) setPending(false);
    }
  }

  return (
    <div
      ref={container}
      className="support-start-consultation"
      onKeyDown={(event) => {
        if (event.key === 'Escape' && open && !pending) {
          setOpen(false);
          trigger.current?.focus();
        }
      }}
    >
      <button
        ref={trigger}
        type="button"
        className="button button--primary"
        aria-expanded={open}
        aria-controls="support-consultation-options"
        disabled={pending}
        onClick={() => setOpen((value) => !value)}
      >
        문의 하기
      </button>
      {open && (
        <div
          id="support-consultation-options"
          className="support-start-options"
          role="group"
          aria-label="문의 유형 선택"
        >
          <button
            type="button"
            className="button"
            disabled={pending}
            aria-busy={pending}
            onClick={() => void start()}
          >
            {pending ? '문의 채팅방 여는 중…' : '제작 문의'}
          </button>
          <button type="button" className="button" disabled>
            일반 문의 (예정)
          </button>
          {error && (
            <p className="support-error" role="alert">
              {error}
            </p>
          )}
        </div>
      )}
    </div>
  );
}
