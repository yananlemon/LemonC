#pragma once
#include <QtWidgets>
const char *theme=R"(
QWidget{font:14px "Microsoft YaHei UI";color:#162440;}
QWidget#studio,QWidget#dock{background:#294569;}
QWidget#tools,QMenuBar{background:qlineargradient(x1:0,y1:0,x2:0,y2:1,stop:0 #f5f8fe,stop:1 #c7d6eb);}
QMenuBar{padding:2px;border-bottom:1px solid #9caec9;}
QMenuBar::item{padding:3px 10px;}
QMenuBar::item:selected,QMenu::item:selected{background:#ffe6a1;color:#101928;}
QMenu{background:#f9fbff;border:1px solid #7d93b4;padding:4px;}
QWidget#header,QWidget#foot{background:qlineargradient(x1:0,y1:0,x2:0,y2:1,stop:0 #6488b8,stop:0.48 #395f92,stop:0.51 #325381,stop:1 #243f68);border:1px solid #7895bc;}
#header QLabel,#foot QLabel{color:white;background:transparent;font-weight:600;}
#foot QLabel{font:13px "Microsoft YaHei UI";}
QPushButton,QComboBox{padding:4px 10px;border:1px solid #768eb2;border-radius:3px;background:qlineargradient(x1:0,y1:0,x2:0,y2:1,stop:0 white,stop:.5 #e9eff9,stop:.51 #d5e1f2,stop:1 #c3d5ed);}
#tools QPushButton{background:transparent;border:1px solid transparent;padding:4px 8px;}
QPushButton:hover,#tools QPushButton:hover{background:#ffebba;border:1px solid #d49c39;}
QPushButton:pressed,#tools QPushButton:pressed{background:#ffc964;}
QPushButton:disabled{color:#8494a8;}
QComboBox{background:#fff;padding:3px 8px;}
QComboBox QAbstractItemView,QPlainTextEdit,QTableWidget{background:white;color:#10182b;selection-background-color:#143981;selection-color:white;}
QPlainTextEdit,QTableWidget{font:16px "Consolas";border:1px solid #8ea4c2;}
QPlainTextEdit#output{font:15px "Consolas";padding:4px;}
QPlainTextEdit#memory{background:#f3f7fe;padding:6px;}
QTabBar::tab{margin:4px 2px 0 0;padding:6px 19px;border:1px solid #718cae;border-top-left-radius:5px;border-top-right-radius:5px;background:qlineargradient(x1:0,y1:0,x2:0,y2:1,stop:0 white,stop:.49 #dbe6f4,stop:.51 #c1d3e9,stop:1 #b1c4df);}
QTabBar::tab:hover{background:#f6f9ff;}
QTabBar::tab:selected{margin-top:1px;font-weight:bold;border-color:#f5bd54;background:qlineargradient(x1:0,y1:0,x2:0,y2:1,stop:0 #fff9db,stop:.48 #ffe7a7,stop:.51 #ffd473,stop:1 #ffe8aa);}
QTabBar#outputs::tab{padding:4px 15px;}
QSplitter::handle{background:#304c72;}
QHeaderView::section{background:#deebfa;padding:6px;border:1px solid #bccde2;}
QTableWidget{alternate-background-color:#f2f7ff;}
QCheckBox{spacing:6px;}
QLabel#status{background:white;padding:6px;}
)";
inline QIcon glyph(QString name){
    QPixmap pix(48,48);pix.fill(Qt::transparent);
    QPainter p(&pix);p.setRenderHint(QPainter::Antialiasing);p.scale(2,2);
    p.setPen(QPen(QColor("#304a79"),1.2));
    if(name=="lemon"){
        p.setBrush(QColor("#ffdc22"));p.drawEllipse(QRectF(2,5,18,16));
        p.setBrush(QColor("#67ae39"));p.drawEllipse(QRectF(13,1,9,5));
        p.setPen(QPen(Qt::white,2));p.drawArc(5,8,12,11,90*16,75*16);
    }else if(name=="save"){
        p.setBrush(QColor("#477bc1"));p.drawRoundedRect(3,2,18,20,1,1);
        p.setBrush(Qt::white);p.drawRect(6,2,11,7);p.drawRect(6,13,12,9);
        p.fillRect(13,3,3,5,QColor("#294675"));
    }else if(name=="open"){
        p.setBrush(QColor("#ffe984"));p.drawPolygon(QPolygonF{{1,5},{9,5},{11,8},{20,8},{20,20},{1,20}});
        p.setBrush(QColor("#ffd14d"));p.drawPolygon(QPolygonF{{1,20},{5,11},{23,11},{19,20}});
    }else if(name=="run"){
        p.setBrush(QColor("#51bc38"));p.setPen(QColor("#166319"));p.drawPolygon(QPolygonF{{5,2},{21,12},{5,22}});
    }else if(name=="tree"){
        p.drawPolyline(QPolygonF{{5,17},{5,11},{19,11},{19,17}});p.drawLine(12,5,12,11);
        p.setBrush(QColor("#ffdb43"));for(auto a:{QPoint(9,1),QPoint(2,15),QPoint(16,15)})p.drawRect(a.x(),a.y(),6,6);
    }else if(name=="doc"){
        p.setBrush(Qt::white);p.drawRect(4,2,16,20);for(int i:{7,11,15})p.drawLine(7,i,17,i);
    }else{
        p.setPen(QColor("#1b4a91"));p.setFont(QFont("Segoe UI Symbol",13,QFont::Bold));p.drawText(QRect(0,0,24,24),Qt::AlignCenter,name);
    }
    return QIcon(pix);
}
inline QHBoxLayout* band(QVBoxLayout* v,QString name){
    auto bar=new QWidget;bar->setObjectName(name);v->addWidget(bar);
    auto h=new QHBoxLayout(bar);h->setContentsMargins(7,3,7,3);h->setSpacing(5);
    bar->setMinimumHeight(name=="foot"?26:36);return h;
}
