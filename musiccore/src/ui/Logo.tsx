import webm from "./assets/logo-loop.webm";
import mp4 from "./assets/logo-loop.mp4";
import still from "./assets/logo.jpg";

/** The MusicCore logo: a short 3D loop, or the still picture when motion is turned down. */
export function Logo({ size = 96 }: { size?: number }) {
  const stillOnly = typeof matchMedia === "function" && matchMedia("(prefers-reduced-motion: reduce)").matches;
  const style = { width: size, height: size };
  if (stillOnly) return <img className="mc-logo" src={still} alt="" style={style} />;
  return (
    <video className="mc-logo" poster={still} autoPlay muted loop playsInline aria-hidden="true" style={style}>
      <source src={webm} type="video/webm" />
      <source src={mp4} type="video/mp4" />
    </video>
  );
}
