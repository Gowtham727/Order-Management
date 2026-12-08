import { Link, useLocation, useNavigate } from 'react-router-dom';

function Navigation({ theme, toggleTheme }) {
  const location = useLocation();
  const navigate = useNavigate();
  const isAuthenticated = localStorage.getItem('isAuthenticated') === 'true';

  const isActive = (path) => location.pathname === path;

  const navLinkStyle = (path) => ({
    textDecoration: 'none',
    color: isActive(path) ? 'var(--primary-color)' : 'var(--text-main)',
    padding: '0.5rem 1rem',
    borderRadius: '8px',
    backgroundColor: isActive(path) ? 'rgba(99, 102, 241, 0.1)' : 'transparent',
    transition: 'all 0.3s ease',
    fontWeight: isActive(path) ? '600' : '500'
  });

  const handleLogout = () => {
    localStorage.removeItem('isAuthenticated');
    navigate('/login');
  };

  return (
    <nav className="glass-card" style={{ 
      display: 'flex', 
      gap: '1rem', 
      marginBottom: '2rem',
      padding: '1rem 2rem',
      alignItems: 'center',
      justifyContent: 'space-between',
      position: 'sticky',
      top: '1rem',
      zIndex: 100
    }}>
      <div style={{ display: 'flex', gap: '1rem', alignItems: 'center' }}>
        <div style={{ fontWeight: '800', fontSize: '1.25rem', color: 'var(--primary-color)', marginRight: '1rem' }}>
          NEXUS
        </div>
        <Link to="/" style={navLinkStyle('/')}>Products</Link>
        <Link to="/add-product" style={navLinkStyle('/add-product')}>Add Product</Link>
      </div>
      
      <div style={{ display: 'flex', gap: '1rem', alignItems: 'center' }}>
        <button 
          onClick={toggleTheme}
          style={{
            background: 'transparent',
            border: 'none',
            fontSize: '1.5rem',
            cursor: 'pointer',
            padding: '0.25rem',
            transition: 'transform 0.3s ease'
          }}
          title={`Switch to ${theme === 'light' ? 'Dark' : 'Light'} Mode`}
        >
          {theme === 'light' ? '🌙' : '☀️'}
        </button>

        {!isAuthenticated ? (
          <>
            <Link to="/login" style={navLinkStyle('/login')}>Login</Link>
            <Link to="/register" style={{
              ...navLinkStyle('/register'),
              backgroundColor: 'var(--primary-color)',
              color: 'white'
            }}>Register</Link>
          </>
        ) : (
          <button 
            onClick={handleLogout}
            style={{
              ...navLinkStyle(''),
              border: '1px solid var(--error-color)',
              cursor: 'pointer',
              backgroundColor: 'transparent',
              color: 'var(--error-color)'
            }}
          >
            Logout
          </button>
        )}
      </div>
    </nav>
  );
}

export default Navigation;
