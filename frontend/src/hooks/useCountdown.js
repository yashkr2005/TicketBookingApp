import { useEffect, useState } from 'react';

const TATKAL_OPEN_HOUR = 10; // Tatkal window opens at 10:00 local time

/**
 * Countdown to the next Tatkal window (today's 10:00 if not passed, else tomorrow's).
 * Returns { hours, minutes, seconds, isOpen }.
 */
export function useCountdown() {
  const calculate = () => {
    const now = new Date();
    const target = new Date(now);
    target.setHours(TATKAL_OPEN_HOUR, 0, 0, 0);
    if (now >= target) {
      target.setDate(target.getDate() + 1);
    }
    const diff = Math.max(0, target - now);
    return {
      hours: Math.floor(diff / 3_600_000),
      minutes: Math.floor((diff % 3_600_000) / 60_000),
      seconds: Math.floor((diff % 60_000) / 1000),
      isOpen: diff === 0,
    };
  };

  const [time, setTime] = useState(calculate);

  useEffect(() => {
    const id = setInterval(() => setTime(calculate()), 1000);
    return () => clearInterval(id);
  }, []);

  return time;
}