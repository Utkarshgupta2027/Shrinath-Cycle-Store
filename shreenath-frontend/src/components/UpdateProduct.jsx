import VariantEditor, { totalStock, variantMap } from "./VariantEditor";
import { useState, useEffect } from "react";
import { API_BASE_URL } from "../config";
import { useParams, useNavigate } from "react-router-dom";
import axios from "../api/axiosInstance";
import "../styles/components/UpdateProduct.css";
import { getAuthHeaders, getStoredUser, isAdminUser } from "../utils/auth";

const formatDateForInput = (value) => {
  if (!value) {
    return "";
  }

  if (typeof value === "string" && value.includes("-")) {
    const parts = value.split("-");
    if (parts.length === 3) {
      if (parts[0].length === 4) {
        return value;
      } else if (parts[2].length === 4) {
        return `${parts[2]}-${parts[1]}-${parts[0]}`;
      }
    }
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return "";
  }

  return date.toISOString().split("T")[0];
};

const formatDateDdMmYyyy = (isoDate) => {
  if (!isoDate) {
    return null;
  }

  if (typeof isoDate === "string" && isoDate.includes("-")) {
    const parts = isoDate.split("-");
    if (parts.length === 3) {
      if (parts[0].length === 2 && parts[2].length === 4) {
        return isoDate;
      } else if (parts[0].length === 4) {
        return `${parts[2]}-${parts[1]}-${parts[0]}`;
      }
    }
  }

  const date = new Date(isoDate);
  if (Number.isNaN(date.getTime())) {
    return null;
  }

  const dd = String(date.getDate()).padStart(2, "0");
  const mm = String(date.getMonth() + 1).padStart(2, "0");
  const yyyy = date.getFullYear();
  return `${dd}-${mm}-${yyyy}`;
};

const UpdateProduct = () => {
  const navigate = useNavigate();
  const { id } = useParams();
  const user = getStoredUser();
  const isAdmin = isAdminUser(user);

  const [image, setImage] = useState(null);
  const [previewUrl, setPreviewUrl] = useState("");
  const [statusMessage, setStatusMessage] = useState("");
  const [errorMessage, setErrorMessage] = useState("");
  const [rows, setRows] = useState([]);
  const [updateProduct, setUpdateProduct] = useState({
    id: null,
    name: "",
    description: "",
    brand: "",
    price: "",
    category: "",
    releaseDate: "",
    productAvailable: false,
    stockQuantity: "",
  });

  useEffect(() => {
    if (!isAdmin) {
      navigate("/");
      return;
    }

    const fetchProduct = async () => {
      try {
        const response = await axios.get(`${API_BASE_URL}/api/product/${id}`);
        const product = response.data;

        setRows(Object.entries(product.variants || {}));
        setUpdateProduct({
          id: product.id,
          name: product.name || "",
          description: product.desc || "",
          brand: product.brand || "",
          price: product.price || "",
          category: product.category || "",
          releaseDate: formatDateForInput(product.releaseDate),
          productAvailable: Boolean(product.available),
          stockQuantity: product.quantity || "",
        });

        setPreviewUrl(`${API_BASE_URL}/api/product/${id}/image`);
      } catch (error) {
        console.error("Error fetching product or image:", error);
        setErrorMessage("Failed to load product details.");
      }
    };

    fetchProduct();
  }, [id, isAdmin, navigate]);

  const handleSubmit = async (e) => {
    e.preventDefault();

    if (!isAdmin) {
      setErrorMessage("Only the admin can update products.");
      navigate("/");
      return;
    }

    setErrorMessage("");
    const variants = variantMap(rows);
    if (!variants) return setErrorMessage("Enter a unique name for each variant.");
    const form = new FormData();

    if (image) {
      form.append("imgFile", image);
    }

    const productData = {
      id: updateProduct.id,
      name: updateProduct.name,
      brand: updateProduct.brand,
      desc: updateProduct.description,
      price: updateProduct.price?.toString() ?? "0",
      category: updateProduct.category,
      releaseDate: formatDateDdMmYyyy(updateProduct.releaseDate),
      variants,
      quantity: rows.length ? totalStock(rows) : Number(updateProduct.stockQuantity) || 0,
      available: updateProduct.productAvailable,
    };

    form.append(
      "product",
      new Blob([JSON.stringify(productData)], { type: "application/json" })
    );

    try {
      await axios.put(`${API_BASE_URL}/api/product/${id}`, form, {
        headers: { "Content-Type": "multipart/form-data", ...getAuthHeaders() },
      });
      setStatusMessage("Product updated successfully.");
      navigate("/admin");
    } catch (error) {
      console.error("Error updating:", error.response ? error.response.data : error);
      const detail =
        typeof error.response?.data === "string"
          ? error.response.data
          : error.response?.data?.message || "Failed to update product.";
      setErrorMessage(detail);
    }
  };

  const handleChange = (e) => {
    setUpdateProduct({ ...updateProduct, [e.target.name]: e.target.value });
  };

  const handleImageChange = (e) => {
    const file = e.target.files[0] || null;
    setImage(file);
    if (file) {
      setPreviewUrl(URL.createObjectURL(file));
    }
  };

  const BICYCLE_SUBCATEGORIES = ["Mountain", "City", "Kids", "Ladies", "Sports", "Electric"];
  const PARTS_CATEGORIES = ["Parts", "Spare Parts", "Tyre", "Tube", "Chain", "Brake", "Pedal", "Rim", "Seat", "Handle", "Frame"];
  const ACCESSORIES_CATEGORIES = ["Accessories", "Helmet", "Light", "Lock", "Bottle", "Carrier", "Bag", "Pump", "Bell"];
  const TOOLS_CATEGORIES = ["Tools", "Repair Kit", "Wrench", "Spanner", "Allen Key", "Maintenance Kit"];
  const NEW_ARRIVAL_CATEGORIES = ["New Arrivals"];

  return (
    <div className="update-container">
      <div className="update-card">
        {!isAdmin ? (
          <h1 className="update-title">Admin Access Only</h1>
        ) : (
          <>
            <h1 className="update-title">Update Product</h1>
            {statusMessage ? <div className="alert alert-success">{statusMessage}</div> : null}
            {errorMessage ? <div className="alert alert-danger">{errorMessage}</div> : null}

            <form onSubmit={handleSubmit} className="update-form">
              <div className="form-group">
                <label>Name</label>
                <input
                  name="name"
                  value={updateProduct.name}
                  onChange={handleChange}
                />
              </div>

              <div className="form-group">
                <label>Brand</label>
                <input
                  name="brand"
                  value={updateProduct.brand}
                  onChange={handleChange}
                />
              </div>

              <div className="form-group full">
                <label>Description</label>
                <input
                  name="description"
                  value={updateProduct.description}
                  onChange={handleChange}
                />
              </div>

              <div className="form-group">
                <label>Price</label>
                <input
                  type="number"
                  name="price"
                  value={updateProduct.price}
                  onChange={handleChange}
                />
              </div>

              <div className="form-group">
                <label>Category</label>
                <select
                  name="category"
                  value={updateProduct.category}
                  onChange={handleChange}
                >
                  <option value="">Select category</option>
                  <optgroup label="Bicycle">
                    {BICYCLE_SUBCATEGORIES.map((category) => (
                      <option key={category} value={category}>
                        {category}
                      </option>
                    ))}
                  </optgroup>
                  <optgroup label="Parts">
                    {PARTS_CATEGORIES.map((category) => (
                      <option key={category} value={category}>
                        {category}
                      </option>
                    ))}
                  </optgroup>
                  <optgroup label="Accessories">
                    {ACCESSORIES_CATEGORIES.map((category) => (
                      <option key={category} value={category}>
                        {category}
                      </option>
                    ))}
                  </optgroup>
                  <optgroup label="Tools">
                    {TOOLS_CATEGORIES.map((category) => (
                      <option key={category} value={category}>
                        {category}
                      </option>
                    ))}
                  </optgroup>
                  <optgroup label="New Arrivals">
                    {NEW_ARRIVAL_CATEGORIES.map((category) => (
                      <option key={category} value={category}>
                        {category}
                      </option>
                    ))}
                  </optgroup>
                </select>
              </div>

              <div className="form-group">
                <label>Release Date</label>
                <input
                  type="date"
                  name="releaseDate"
                  value={updateProduct.releaseDate}
                  onChange={handleChange}
                />
              </div>

              <div className="form-group">
                <label>Stock Quantity</label>
                <input
                  type="number"
                  name="stockQuantity"
                  readOnly={rows.length > 0}
                  value={rows.length ? totalStock(rows) : updateProduct.stockQuantity}
                  onChange={handleChange}
                />
              </div>
              <VariantEditor rows={rows} onChange={setRows} />

              <div className="form-group full">
                <label>Product Image</label>
                {previewUrl && (
                  <img
                    src={previewUrl}
                    alt="Product"
                    className="preview-img"
                  />
                )}
                <input type="file" accept="image/*" onChange={handleImageChange} />
              </div>

              <div className="checkbox-group">
                <input
                  type="checkbox"
                  checked={updateProduct.productAvailable}
                  onChange={(e) =>
                    setUpdateProduct({
                      ...updateProduct,
                      productAvailable: e.target.checked,
                    })
                  }
                />
                <label>Product Available</label>
              </div>

              <button type="submit" className="submit-btn">
                Update Product
              </button>
            </form>
          </>
        )}

        <button className="back-btn" onClick={() => navigate(-1)}>
          Back
        </button>
      </div>
    </div>
  );
};

export default UpdateProduct;
