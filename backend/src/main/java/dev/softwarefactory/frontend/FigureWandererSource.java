package dev.softwarefactory.frontend;

/** Supplies the reusable, factory-owned Three.js scene for animated selector plans. */
final class FigureWandererSource {
    private FigureWandererSource() {}

    static String source() {
        return """
                import { useEffect, useRef, useState } from 'react';
                import { createPortal } from 'react-dom';
                import * as THREE from 'three';

                function material(color) {
                  return new THREE.MeshStandardMaterial({ color, roughness: 0.78 });
                }

                function addMesh(group, geometry, surface, position, rotation = [0, 0, 0]) {
                  const mesh = new THREE.Mesh(geometry, surface);
                  mesh.position.set(...position);
                  mesh.rotation.set(...rotation);
                  group.add(mesh);
                  return mesh;
                }

                function makeFigure(name) {
                  const kind = String(name).toLowerCase();
                  const colors = kind.includes('horse')
                    ? { coat: 0x9a5837, light: 0xd49b62, dark: 0x39251f, ear: 0x4a2d24 }
                    : kind.includes('cat')
                      ? { coat: 0xd99154, light: 0xf3c38f, dark: 0x5c382c, ear: 0xb9685d }
                      : { coat: 0xc98e55, light: 0xf0c99c, dark: 0x49352c, ear: 0x77523d };
                  const coat = material(colors.coat);
                  const light = material(colors.light);
                  const dark = material(colors.dark);
                  const ear = material(colors.ear);
                  const black = material(0x292321);
                  const root = new THREE.Group();

                  addMesh(root, new THREE.CapsuleGeometry(0.48, 1.2, 4, 8), coat, [0, 0, 0], [0, 0, Math.PI / 2]);
                  addMesh(root, new THREE.SphereGeometry(0.48, 10, 8), coat, [0.95, 0.48, 0]);
                  addMesh(root, new THREE.SphereGeometry(kind.includes('horse') ? 0.19 : 0.29, 8, 6), light,
                    [1.32, 0.3, 0.02], [0, 0, -0.15]);
                  addMesh(root, new THREE.SphereGeometry(0.055, 8, 6), black, [1.04, 0.58, 0.39]);
                  addMesh(root, new THREE.SphereGeometry(0.055, 8, 6), black, [1.04, 0.58, -0.39]);

                  if (kind.includes('horse')) {
                    addMesh(root, new THREE.CapsuleGeometry(0.2, 0.72, 3, 7), dark, [0.7, 0.72, 0], [0, 0, -0.45]);
                    addMesh(root, new THREE.CapsuleGeometry(0.08, 0.56, 2, 6), dark, [0.62, 0.93, 0], [0, 0, -0.4]);
                    addMesh(root, new THREE.ConeGeometry(0.13, 0.35, 6), ear, [0.88, 0.92, 0.2], [0, 0, -0.15]);
                    addMesh(root, new THREE.ConeGeometry(0.13, 0.35, 6), ear, [0.88, 0.92, -0.2], [0, 0, -0.15]);
                  } else if (kind.includes('cat')) {
                    addMesh(root, new THREE.ConeGeometry(0.2, 0.48, 5), ear, [0.78, 0.91, 0.27], [0, 0, -0.22]);
                    addMesh(root, new THREE.ConeGeometry(0.2, 0.48, 5), ear, [0.78, 0.91, -0.27], [0, 0, -0.22]);
                    addMesh(root, new THREE.CapsuleGeometry(0.11, 0.72, 3, 6), coat, [-0.91, 0.32, 0], [0, 0, 1.05]);
                  } else {
                    addMesh(root, new THREE.SphereGeometry(0.2, 8, 6), dark, [0.77, 0.82, 0.29], [0, 0, 0.45]);
                    addMesh(root, new THREE.SphereGeometry(0.2, 8, 6), dark, [0.77, 0.82, -0.29], [0, 0, 0.45]);
                    addMesh(root, new THREE.CapsuleGeometry(0.12, 0.55, 3, 6), coat, [-0.91, 0.25, 0], [0, 0, 1.05]);
                  }

                  const legs = [];
                  for (const x of [-0.63, 0.63]) for (const z of [-0.28, 0.28]) {
                    const pivot = new THREE.Group();
                    pivot.position.set(x, -0.28, z);
                    addMesh(pivot, new THREE.CylinderGeometry(0.095, 0.12, 0.72, 7), coat, [0, -0.32, 0]);
                    addMesh(pivot, new THREE.SphereGeometry(0.13, 7, 5), dark, [0.06, -0.67, 0]);
                    root.add(pivot);
                    legs.push(pivot);
                  }
                  return { root, legs };
                }

                export default function FigureWanderer({ figureName }) {
                  const canvas = useRef(null);
                  const [unsupported, setUnsupported] = useState(false);

                  useEffect(() => {
                    let renderer;
                    let frame = 0;
                    let figure;
                    let resize;
                    try {
                      renderer = new THREE.WebGLRenderer({ canvas: canvas.current, alpha: true,
                        antialias: true, preserveDrawingBuffer: true });
                      renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
                      renderer.setClearColor(0x000000, 0);
                      const scene = new THREE.Scene();
                      scene.add(new THREE.HemisphereLight(0xffffff, 0x66735c, 2.2));
                      const sun = new THREE.DirectionalLight(0xffffff, 2.5);
                      sun.position.set(-4, 8, 10);
                      scene.add(sun);
                      const aspect = Math.max(window.innerWidth / Math.max(window.innerHeight, 1), 0.1);
                      const camera = new THREE.OrthographicCamera(-aspect * 5, aspect * 5, 5, -5, 0.1, 80);
                      camera.position.set(0, 0, 24);
                      camera.lookAt(0, 0, 0);
                      figure = makeFigure(figureName);
                      scene.add(figure.root);

                      resize = () => {
                        const width = Math.max(window.innerWidth, 1);
                        const height = Math.max(window.innerHeight, 1);
                        const ratio = width / height;
                        camera.left = -ratio * 5;
                        camera.right = ratio * 5;
                        camera.top = 5;
                        camera.bottom = -5;
                        camera.updateProjectionMatrix();
                        renderer.setSize(width, height, false);
                      };
                      resize();
                      window.addEventListener('resize', resize);
                      setUnsupported(false);
                      const animate = (now) => {
                        const time = now * 0.001;
                        const ratio = Math.max(window.innerWidth / Math.max(window.innerHeight, 1), 0.1);
                        figure.root.position.x = Math.sin(time * 0.52) * ratio * 3.8;
                        figure.root.position.y = Math.cos(time * 0.61) * 2.3;
                        figure.root.rotation.y = Math.sin(time * 0.52) < 0 ? Math.PI : 0;
                        figure.legs.forEach((leg, index) => {
                          leg.rotation.z = Math.sin(time * 9 + (index % 2) * Math.PI) * 0.52;
                        });
                        renderer.render(scene, camera);
                        frame = window.requestAnimationFrame(animate);
                      };
                      frame = window.requestAnimationFrame(animate);
                    } catch {
                      setUnsupported(true);
                    }
                    return () => {
                      if (frame) window.cancelAnimationFrame(frame);
                      if (resize) window.removeEventListener('resize', resize);
                      if (figure?.root) figure.root.traverse((object) => {
                        object.geometry?.dispose();
                        if (Array.isArray(object.material)) object.material.forEach((surface) => surface.dispose());
                        else object.material?.dispose();
                      });
                      renderer?.dispose();
                    };
                  }, [figureName]);

                  return createPortal(<div className="figure-wanderer" aria-hidden="true">
                    <canvas ref={canvas} />
                    {unsupported && <span className="figure-wanderer__fallback">3D preview is unavailable in this browser.</span>}
                  </div>, document.body);
                }
                """;
    }
}
