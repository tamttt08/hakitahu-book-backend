package com.hakitahu.bookstore.service.impl;

import com.hakitahu.bookstore.dto.cart.AddToCartRequest;
import com.hakitahu.bookstore.dto.cart.CartDTO;
import com.hakitahu.bookstore.dto.cart.CartItemDTO;
import com.hakitahu.bookstore.dto.cart.SyncCartRequest;
import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.entity.Cart;
import com.hakitahu.bookstore.entity.CartItem;
import com.hakitahu.bookstore.entity.Promotion;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.BookRepository;
import com.hakitahu.bookstore.repository.CartItemRepository;
import com.hakitahu.bookstore.repository.CartRepository;
import com.hakitahu.bookstore.repository.PromotionRepository;
import com.hakitahu.bookstore.service.CartService;
import com.hakitahu.bookstore.util.PromotionPriceUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@Transactional
public class CartServiceImpl implements CartService {

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final BookRepository bookRepository;
    private final PromotionRepository promotionRepository;

    public CartServiceImpl(CartRepository cartRepository,
                           CartItemRepository cartItemRepository,
                           BookRepository bookRepository,
                           PromotionRepository promotionRepository) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.bookRepository = bookRepository;
        this.promotionRepository = promotionRepository;
    }

    private Cart getOrCreateCart(User user) {
        return cartRepository.findByUser(user)
                .orElseGet(() -> cartRepository.save(new Cart(user)));
    }

    @Override
    public CartDTO getCartForUser(User user) {
        Cart cart = getOrCreateCart(user);
        return convertToDTO(cart);
    }

    @Override
    public CartDTO addToCart(User user, AddToCartRequest request) {
        if (request.getBookId() == null) {
            throw new IllegalArgumentException("Mã sách không được để trống!");
        }

        int quantityToAdd = (request.getQuantity() == null || request.getQuantity() <= 0) ? 1 : request.getQuantity();

        Book book = bookRepository.findById(request.getBookId())
                .orElseThrow(() -> new RuntimeException("Không tìm thấy sách với mã: " + request.getBookId()));

        if (Boolean.FALSE.equals(book.getStatus())) {
            throw new RuntimeException("Sách này hiện đã ngừng kinh doanh!");
        }

        int stock = book.getQuantity() != null ? book.getQuantity() : 0;
        if (stock <= 0) {
            throw new RuntimeException("Sách \"" + book.getTitle() + "\" hiện đã hết hàng!");
        }

        Cart cart = getOrCreateCart(user);

        CartItem item = cartItemRepository.findByCartAndBook(cart, book)
                .orElse(null);

        if (item == null) {
            if (quantityToAdd > stock) {
                quantityToAdd = stock;
            }
            item = new CartItem(cart, book, quantityToAdd);
        } else {
            int newQuantity = item.getQuantity() + quantityToAdd;
            if (newQuantity > stock) {
                newQuantity = stock;
            }
            item.setQuantity(newQuantity);
        }

        cartItemRepository.save(item);
        return convertToDTO(cart);
    }

    @Override
    public CartDTO updateQuantity(User user, Integer cartItemId, Integer quantity) {
        Cart cart = getOrCreateCart(user);
        CartItem item = cartItemRepository.findById(cartItemId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy sản phẩm trong giỏ hàng!"));

        if (!item.getCart().getCartId().equals(cart.getCartId())) {
            throw new RuntimeException("Sản phẩm không thuộc giỏ hàng của bạn!");
        }

        if (quantity == null || quantity <= 0) {
            cartItemRepository.delete(item);
        } else {
            Book book = item.getBook();
            int stock = book.getQuantity() != null ? book.getQuantity() : 0;
            if (quantity > stock) {
                quantity = stock;
            }
            item.setQuantity(quantity);
            cartItemRepository.save(item);
        }

        return convertToDTO(cart);
    }

    @Override
    public CartDTO removeItem(User user, Integer cartItemId) {
        Cart cart = getOrCreateCart(user);
        CartItem item = cartItemRepository.findById(cartItemId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy sản phẩm trong giỏ hàng!"));

        if (!item.getCart().getCartId().equals(cart.getCartId())) {
            throw new RuntimeException("Sản phẩm không thuộc giỏ hàng của bạn!");
        }

        cartItemRepository.delete(item);
        return convertToDTO(cart);
    }

    @Override
    public void clearCart(User user) {
        Cart cart = getOrCreateCart(user);
        cartItemRepository.deleteByCart(cart);
    }

    @Override
    public CartDTO syncCart(User user, SyncCartRequest request) {
        if (request != null && request.getItems() != null) {
            for (AddToCartRequest itemReq : request.getItems()) {
                try {
                    addToCart(user, itemReq);
                } catch (Exception ignored) {
                    // Nếu sách không còn tồn tại hoặc hết hàng, bỏ qua để tiếp tục đồng bộ các món khác
                }
            }
        }
        Cart cart = getOrCreateCart(user);
        return convertToDTO(cart);
    }

    private CartDTO convertToDTO(Cart cart) {
        List<CartItem> items = cartItemRepository.findByCart(cart);
        List<Promotion> activePromos = promotionRepository.findActivePromotions(LocalDateTime.now());
        List<CartItemDTO> itemDTOs = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int totalQty = 0;

        for (CartItem item : items) {
            Book book = item.getBook();
            BigDecimal price = PromotionPriceUtil.resolveEffectivePrice(book, activePromos);
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            BigDecimal subTotal = price.multiply(BigDecimal.valueOf(qty));

            total = total.add(subTotal);
            totalQty += qty;

            itemDTOs.add(CartItemDTO.builder()
                    .cartItemId(item.getCartItemId())
                    .bookId(book.getBookId())
                    .bookTitle(book.getTitle())
                    .bookAuthor(book.getAuthor())
                    .bookImage(book.getImage())
                    .quantity(qty)
                    .stockQuantity(book.getQuantity() != null ? book.getQuantity() : 0)
                    .price(price)
                    .subTotal(subTotal)
                    .build());
        }

        return CartDTO.builder()
                .cartId(cart.getCartId())
                .userId(cart.getUser() != null ? cart.getUser().getUserId() : null)
                .totalQuantity(totalQty)
                .cartTotal(total)
                .items(itemDTOs)
                .build();
    }
}
