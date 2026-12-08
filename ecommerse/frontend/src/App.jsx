import { useState, useEffect } from 'react';
import { BrowserRouter as Router, Routes, Route, Navigate } from 'react-router-dom';
import ProductForm from './components/ProductForm';
import ProductList from './components/ProductList';
import Login from './components/Login';
import Register from './components/Register';
import Navigation from './components/Navigation';

const API_URL = 'http://localhost:8080/api/products';

const ProtectedRoute = ({ children }) => {
  const [isValidating, setIsValidating] = useState(true);
  const [isAuthenticated, setIsAuthenticated] = useState(false);

  useEffect(() => {
    const verifyAuth = async () => {
      if (localStorage.getItem('isAuthenticated') !== 'true') {
        setIsValidating(false);
        return;
      }
      try {
        const res = await fetch('http://localhost:8080/verify', { credentials: 'include' });
        if (res.ok) {
          setIsAuthenticated(true);
        } else {
          localStorage.removeItem('isAuthenticated');
        }
      } catch (err) {
        localStorage.removeItem('isAuthenticated');
      } finally {
        setIsValidating(false);
      }
    };
    verifyAuth();
  }, []);

  if (isValidating) return <div className="empty-state" style={{marginTop: '2rem'}}>Verifying session...</div>;
  if (!isAuthenticated) return <Navigate to="/login" replace />;
  return children;
};

function App() {
  const [products, setProducts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [searchName, setSearchName] = useState('');
  
  // Theme Management
  const [theme, setTheme] = useState(() => {
    return localStorage.getItem('theme') || 'dark';
  });

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('theme', theme);
  }, [theme]);

  const toggleTheme = () => {
    setTheme(prev => (prev === 'light' ? 'dark' : 'light'));
  };

    const fetchProducts = async (name = '') => {
      try {
        setLoading(true);
        let url = API_URL;
        if (name) {
          url = `${API_URL}/${encodeURIComponent(name)}`;
        }
      const response = await fetch(url, { credentials: 'include' });
      if (!response.ok) {
        if (response.status === 404 || response.status === 204) {
          setProducts([]);
          setError(null);
          return;
        }
        throw new Error('Failed to fetch products');
      }
      
      const text = await response.text();
      if (!text) {
          setProducts([]);
          return;
      }
      
      const data = JSON.parse(text);
      setProducts(data || []);
      setError(null);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchProducts();
  }, []);

  const handleSearch = (e) => {
    e.preventDefault();
    fetchProducts(searchName);
  };

  const handleProductAdded = (newProduct) => {
    setProducts((prev) => [...prev, newProduct]);
  };

  return (
    <Router>
      <Navigation theme={theme} toggleTheme={toggleTheme} />
      <div className="container">

        <main>
          <Routes>
            <Route path="/" element={
              <ProtectedRoute>
                <div className="content">
                  <form onSubmit={handleSearch} className="glass-card" style={{ display: 'flex', gap: '1rem', marginBottom: '2.5rem', padding: '1rem', borderRadius: '12px' }}>
                    <div style={{ flex: 1, position: 'relative' }}>
                      <span style={{ position: 'absolute', left: '1rem', top: '50%', transform: 'translateY(-50%)', opacity: 0.5 }}>🔍</span>
                      <input 
                        type="text" 
                        className="form-control" 
                        placeholder="Search products by name..." 
                        value={searchName}
                        onChange={(e) => setSearchName(e.target.value)}
                        style={{ paddingLeft: '2.5rem', border: 'none', backgroundColor: 'var(--bg-dark)' }}
                      />
                    </div>
                    <button type="submit" className="btn" style={{ width: 'auto', padding: '0 2rem' }}>Search</button>
                    {searchName && (
                      <button 
                        type="button" 
                        className="btn" 
                        style={{ backgroundColor: 'transparent', border: '1px solid var(--border-color)', width: 'auto', color: 'inherit' }} 
                        onClick={() => { setSearchName(''); fetchProducts(); }}
                      >
                        Clear
                      </button>
                    )}
                  </form>
                  {error && <div className="glass-card" style={{borderColor: 'var(--error-color)', color: 'var(--error-color)', marginBottom: '2rem'}}>{error}</div>}
                  <ProductList products={products} loading={loading} />
                </div>
              </ProtectedRoute>
            } />
            <Route path="/add-product" element={
              <ProtectedRoute>
                <div style={{ maxWidth: '600px', margin: '0 auto' }}>
                  <ProductForm onProductAdded={handleProductAdded} apiUrl={API_URL} />
                </div>
              </ProtectedRoute>
            } />
            <Route path="/login" element={<Login />} />
            <Route path="/register" element={<Register />} />
          </Routes>
        </main>
      </div>
    </Router>
  );
}

export default App;
