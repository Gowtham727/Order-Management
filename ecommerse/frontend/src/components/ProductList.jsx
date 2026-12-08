function ProductList({ products, loading }) {
  if (loading) {
    return (
      <div className="empty-state">
        <p>Loading products...</p>
      </div>
    );
  }

  if (products.length === 0) {
    return (
      <div className="empty-state">
        <p>No products found. Add some products to get started!</p>
      </div>
    );
  }

  return (
    <div>
      <h2 style={{ fontSize: '1.5rem', marginBottom: '1rem' }}>Product Catalog</h2>
      <div className="product-grid">
        {products.map((item) => {
          const product = item.products || item;
          const isResponse = !!item.products;
          return (
            <div key={product.id} className="glass-card product-card">
              <img 
                src={product.imageUrl || 'https://images.unsplash.com/photo-1505740420928-5e560c06d30e?w=500&q=80'} 
                alt={product.product_name} 
                className="product-image"
                onError={(e) => { e.target.src = 'https://images.unsplash.com/photo-1505740420928-5e560c06d30e?w=500&q=80' }}
              />
              <div className="card-content">
                <h3>{product.product_name}</h3>
                <span className="product-id">ID: {product.id}</span>
                <div className="price">${product.price.toFixed(2)}</div>
                {isResponse && (
                  <div style={{ marginTop: '1rem', padding: '0.5rem', backgroundColor: 'var(--bg-dark)', borderRadius: '4px', fontSize: '0.85rem' }}>
                    <div style={{ color: 'var(--success-color)', marginBottom: '0.25rem' }}>
                      <strong>Source:</strong> {item.source}
                    </div>
                    <div style={{ color: 'var(--primary-color)' }}>
                      <strong>Time:</strong> {item.response_time}ms
                    </div>
                  </div>
                )}
                <button className="btn" style={{ marginTop: '1rem' }}>View Details</button>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}

export default ProductList;
