export default function Button({ children, variant = 'primary', disabled, onClick, type = 'button' }) {
  const cls = ['btn'];
  if (variant === 'tatkal') cls.push('btn-tatkal');
  if (variant === 'ghost') cls.push('btn-ghost');
  return (
    <button type={type} className={cls.join(' ')} disabled={disabled} onClick={onClick}>
      {children}
    </button>
  );
}