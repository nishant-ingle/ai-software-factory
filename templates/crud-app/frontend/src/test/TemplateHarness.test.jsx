import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import App from '../App.jsx';

describe('CRUD application template', () => {
  it('renders the generated application shell', () => {
    render(<App />);
    expect(screen.getByRole('heading', { name: 'Generated application' })).toBeInTheDocument();
  });
});
